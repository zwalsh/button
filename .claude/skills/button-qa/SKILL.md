---
name: button-qa
description: Test the button in a real browser against a local server, checking the screen, the WebSocket messages and the rows in Postgres. Use for manual or agentic QA of any change to pressing, the live count, the button page, its themes, contacts' sessions, or connections.
---

# Button QA

Write a short script for the change you're testing and run it. `run.sh` and `button_qa.py` handle the setup: the build, the `button_qa` database and its migrations, a local server on a free port, and Chromium through Playwright.

```bash
./gradlew assemble
.claude/skills/button-qa/run.sh <scratch dir>/qa <scratch dir>/my_qa.py
```

```python
import asyncio
from button_qa import start, until

async def main():
    async with start() as qa:
        watcher = await qa.person()
        person = await qa.person()
        await person.down()
        qa.check('live count goes up', await watcher.sees(1), await watcher.count())
        await person.up()
        qa.check('live count goes down', await watcher.sees(0), await watcher.count())
        closed = await until(lambda: [row for row in person.rows() if row['released_at']])
        qa.check('one closed press', len(closed) == 1, person.rows())

asyncio.run(main())
```

## Rules
- Local only. Never run QA on production or testbutton: pressing can text real people.
- Always start the server through `run.sh`. It gives the server a clean environment with no Twilio settings. Don't read or load `button.env`.
- Keep scripts and output out of the repo.
- Report a failed check as it is. Don't loosen it to make it pass.

## Deciding what to test
Work out the expected result from the change and its plan before running anything. Compare what the page sent (`person.sent()`), what was stored (`person.rows()`), what other people see (`watcher.count()`) and the server log. For a bug fix, check that the script fails on the old code too.

## Snippets
These all go inside `async with start() as qa:`.

**Several fingers.** Offsets are pixels from the middle of the button.
```python
person = await qa.person()
await person.down(1, dx=-30)
await person.down(2, dx=30)
await person.move(1, dx=-30, dy=300)  # slide off the button
await person.up(1)
await person.up(2)
```

**A touch the system interrupts**, such as an app switch. Real cancels end every finger, so cancel one finger with a made-up event.
```python
person = await qa.person()
await person.down()
await person.cancel()

await person.page.evaluate("""() => {
    window.ids = [];
    document.getElementById('pressMePls').addEventListener('pointerdown', e => ids.push(e.pointerId));
}""")
await person.down(1, dx=-30)
await person.down(2, dx=30)
await person.page.evaluate("""() => document.getElementById('pressMePls').dispatchEvent(
    new PointerEvent('pointercancel', {pointerId: ids[0], bubbles: true}))""")
```

**Mouse.**
```python
person = await qa.person(phone=False)
await person.page.mouse.move(person.x, person.y)
await person.page.mouse.down()
await person.page.mouse.move(person.x + 500, person.y)
await person.page.mouse.up()
await person.page.mouse.click(person.x, person.y, button='right')
```

**Signed in, and a second tab.** Tabs of the same person share cookies.
```python
contact = await qa.contact('Quinn')
second_tab = await qa.person(tab_of=contact)
await second_tab.down()
await second_tab.up()
```

**Leaving mid-press.**
```python
person = await qa.person()
await person.down()
await person.load()  # reload; person.remote and person.rows() now belong to the new connection
await person.down()
await person.page.close()
```

**Hidden tab.** Headless Chromium never hides a tab, so fake it.
```python
person = await qa.person()
await person.down()
await person.page.evaluate("""() => {
    Object.defineProperty(document, 'visibilityState', {value: 'hidden', configurable: true});
    Object.defineProperty(document, 'hidden', {value: true, configurable: true});
    document.dispatchEvent(new Event('visibilitychange'));
}""")
```

**Lost network.** Messages stop but the connection stays open. The server gives up on it after 30 seconds without a ping reply.
```python
person = await qa.person()
await person.down()
await person.context.set_offline(True)
await person.up()
await person.context.set_offline(False)
```

**Themes.** Any `ButtonShape` name; load the page after setting it.
```python
await qa.shape('FIREWORKS')
person = await qa.person()
await person.down()
print(await person.shot('fireworks-pressed'))
await person.up()
await qa.shape('none')
```

**Server restart or crash.** `start()` reuses the port, so open pages reconnect.
```python
import signal
person = await qa.person()
await person.down()
await until(person.rows)
await qa.server.stop()  # or stop(signal.SIGKILL) for a crash
rows = person.rows()
await qa.server.start()
```

**Anything else.** `person.page` and `person.context` are ordinary Playwright objects, `person.frames` has every WebSocket message with its time, and `sql()` and `execute()` query `button_qa`.

## Good to know
- Load tabs one at a time. Each connection has its own `press.remote`, and `load()` finds it in the server log.
- The live count covers everyone connected to the server, so finish one scenario before starting the next.
- Rows are written in the background, and `person.sent()` can lag slightly behind an action, so wait for both with `until()`.
- A press can hold up to 30 seconds after a lost network. Plan for that wait only if you're testing it.
- `button_qa` keeps rows from earlier runs. `person.rows()` ignores them; add a time filter to your own queries.
- If Chromium fails to launch, the Playwright version in `run.sh` no longer matches the installed browser. Update one of them.
- Chromium can't stand in for a real iPhone or Android phone. Say so in the results.

## Keep it cheap
- Run it yourself. The setup is done, so a subagent has little to save you. Use one for long or open-ended exploration.
- Put related checks in one script and print only results. After a failure, rerun only that part.
- View a screenshot only for a failure or a visual change. Images cost far more than text.
