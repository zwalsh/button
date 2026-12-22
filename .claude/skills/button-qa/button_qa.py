"""Helpers for QA scripts, which run.sh starts. See SKILL.md for examples."""
import asyncio
import json
import os
import re
import signal
import socket
import subprocess
import time
import uuid
from contextlib import asynccontextmanager

from playwright.async_api import async_playwright

OUT = os.environ['QA_OUT']


def sql(query):
    """Runs a query on button_qa and returns its rows as dicts. Use execute() for writes."""
    return json.loads(execute(f"select coalesce(json_agg(q), '[]') from ({query}) q"))


def execute(statement):
    env = {'PATH': '/usr/bin:/bin', 'PGPASSWORD': 'button'}
    command = ['psql', '-h', '127.0.0.1', '-U', 'button', '-d', 'button_qa', '-v', 'ON_ERROR_STOP=1', '-qAtc', statement]
    return subprocess.check_output(command, env=env, text=True).strip()


async def until(check, timeout=5):
    """Polls check() (sync or async) until it is truthy. Returns its last value, so callers can assert on it."""
    deadline = time.time() + timeout
    while True:
        value = check()
        if asyncio.iscoroutine(value):
            value = await value
        if value or time.time() > deadline:
            return value
        await asyncio.sleep(.05)


class Server:
    """The server under test. Its environment is built from scratch, so it never has Twilio settings."""

    def __init__(self):
        with socket.socket() as s:
            s.bind(('127.0.0.1', 0))
            self.port = s.getsockname()[1]
        self.url, self.log_path = f'http://127.0.0.1:{self.port}', OUT + '/server.log'
        open(self.log_path, 'w').close()

    async def start(self):
        # HOST needs the port, or the page's WebSocket connects to 8080
        env = {'PATH': '/usr/bin:/bin', 'HOME': OUT + '/server', 'PORT': str(self.port),
               'HOST': f'127.0.0.1:{self.port}', 'WS_PROTOCOL': 'ws', 'ENV': 'DEV',
               'DB_NAME': 'button_qa', 'DB_USER': 'button', 'DB_PASSWORD': 'button'}
        command = [os.environ['QA_JAVA'], '-cp', OUT + '/server/button/lib/*', 'sh.zachwal.button.AppKt',
                   '-P:ktor.deployment.host=127.0.0.1']
        with open(self.log_path, 'a') as log:
            self.process = subprocess.Popen(command, env=env, cwd=OUT + '/server', stdout=log, stderr=log)

        def listening():
            assert self.process.poll() is None, f'server exited, see {self.log_path}'
            with socket.socket() as s:
                return s.connect_ex(('127.0.0.1', self.port)) == 0
        assert await until(listening, 30), 'server did not start'

    async def stop(self, sig=signal.SIGTERM):
        """SIGTERM runs the shutdown hooks. SIGKILL is a crash."""
        if self.process.poll() is None:
            self.process.send_signal(sig)
            await asyncio.to_thread(self.process.wait, 30)

    def log(self):
        return open(self.log_path).read()

    def problems(self):
        return [line for line in self.log().splitlines() if re.search(r' (WARN|ERROR) ', line)]


class Person:
    """One browser tab. `page` is the Playwright page, for anything not covered here."""

    def __init__(self, qa, context, name):
        self.qa, self.context, self.name = qa, context, name
        self.frames, self.touches = [], {}  # frames: (time, 'sent' or 'received', message)

    async def load(self, path='/'):
        """Opens or reloads the button page. Load tabs one at a time: `remote` comes from the server log."""
        start = len(self.qa.server.log())
        await self.page.goto(self.qa.server.url + path)
        found = await until(lambda: re.findall(r'New connection from .*?(\S+)$', self.qa.server.log()[start:], re.M))
        assert len(found) == 1, f'expected one new connection, got {found}'
        self.remote = found[0]  # includes the client port, so it is different for each connection
        await until(lambda: any(kind == 'received' for _, kind, _ in self.frames))
        self.cdp = await self.context.new_cdp_session(self.page)
        await self.locate()

    async def locate(self):
        box = await self.page.locator('#pressMePls').bounding_box()
        self.x, self.y = box['x'] + box['width'] / 2, box['y'] + box['height'] / 2

    def _watch(self, ws):
        ws.on('framesent', lambda text: self.frames.append((time.time(), 'sent', json.loads(text))))
        ws.on('framereceived', lambda text: self.frames.append((time.time(), 'received', json.loads(text))))

    async def _touch(self, kind, points):
        await self.cdp.send('Input.dispatchTouchEvent', {'type': kind, 'touchPoints': points})

    # Fingers are numbered from 1. Offsets are pixels from the middle of the button.
    async def down(self, finger=1, dx=0, dy=0):
        self.touches[finger] = {'id': finger, 'x': self.x + dx, 'y': self.y + dy}
        await self._touch('touchStart', list(self.touches.values()))

    async def move(self, finger, dx, dy):
        self.touches[finger].update(x=self.x + dx, y=self.y + dy)
        await self._touch('touchMove', list(self.touches.values()))

    async def up(self, finger=1):
        await self._touch('touchEnd', [self.touches.pop(finger)])  # naming a point lifts only that finger

    async def cancel(self):
        """The system takes over the touch, such as for an app switch. Cancels every finger."""
        self.touches.clear()
        await self._touch('touchCancel', [])

    async def count(self):
        """The live count on this screen."""
        return int((await self.page.locator('[id^=buttonPressCount]').inner_text()).split(':')[1])

    async def sees(self, count, timeout=2):
        """Whether the live count reaches this number in time."""
        async def matches():
            return await self.count() == count
        return await until(matches, timeout)

    def sent(self):
        return [message['state'] for _, kind, message in self.frames if kind == 'sent']

    def rows(self):
        """This connection's presses, oldest first."""
        return sql(f"select id, contact_id, time, released_at, extract(epoch from released_at - time) seconds "
                   f"from press where remote = '{self.remote}' and time >= to_timestamp({self.qa.started}) order by time, id")

    async def shot(self, label):
        path = f'{OUT}/{self.name}-{label}.png'
        await self.page.screenshot(path=path)
        return path


class QA:
    def __init__(self, server, browser):
        self.server, self.browser, self.started, self.people, self.failed = server, browser, time.time(), 0, 0

    async def person(self, phone=True, path='/', tab_of=None, **context_options):
        """Opens the button page as a new person, or as another tab of an existing one."""
        self.people += 1
        size = {'width': 390, 'height': 844} if phone else {'width': 1280, 'height': 800}
        context = tab_of.context if tab_of else await self.browser.new_context(
            viewport=size, has_touch=phone, is_mobile=phone, **context_options)
        person = Person(self, context, f'person{self.people}')
        person.page = await context.new_page()
        person.page.on('websocket', person._watch)
        await person.load(path)
        return person

    async def contact(self, name='QA', **options):
        """Opens the page signed in as a new contact, using a login link like the ones in texts."""
        token, phone = uuid.uuid4().hex, f'+1555{uuid.uuid4().int % 10**7:07}'
        execute(f"with c as (insert into contact (name, phone_number) values ('{name}', '{phone}') returning id) "
                f"insert into contact_token (token, contact_id, expiration) "
                f"select '{token}', id, now() + interval '1 day' from c")
        return await self.person(path='/?t=' + token, **options)

    async def shape(self, shape):
        """Sets the button's look for pages loaded afterwards: a ButtonShape name, or 'none' for today's default."""
        context = await self.browser.new_context()
        form = {'username': 'qa' + uuid.uuid4().hex[:12], 'password': uuid.uuid4().hex}
        await context.request.post(self.server.url + '/register', form=form)
        execute(f"""insert into role (user_id, role) select id, 'admin' from "user" where username = '{form['username']}'""")
        await context.request.post(self.server.url + '/login', form=form)
        response = await context.request.post(self.server.url + '/admin/config', form={'shape': shape})
        assert response.ok and response.url.endswith('/admin/config'), f'could not set shape: {response.url}'
        await context.close()

    def check(self, label, ok, detail=''):
        """Prints one result and carries on, so one failure doesn't hide the rest."""
        self.failed += not ok
        print('PASS' if ok else 'FAIL', label, '' if ok else detail, flush=True)


@asynccontextmanager
async def start(warm_up=True):
    server = Server()
    try:
        await server.start()
        async with async_playwright() as p:
            browser = await p.chromium.launch()
            qa = QA(server, browser)
            if warm_up:  # the first press after a server start is slow
                person = await qa.person()
                await person.down()
                await person.sees(1)
                await person.up()
                await until(lambda: any(row['released_at'] for row in person.rows()))
                await person.context.close()
            yield qa
            problems = server.problems()
            print(f'{qa.failed} failed; {len(problems)} warnings or errors in {server.log_path}', *problems[:5], sep='\n  ')
            await browser.close()
    finally:
        await server.stop()
    if qa.failed:
        raise SystemExit(1)
