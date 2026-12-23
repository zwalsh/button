# Press duration tracking plan

Goal: track total press time alongside press count, show today's total as a live timer in the UI, and add it to Wrapped for 2027.

Next up: send today's total to clients (step 5). Step 3 (startup sweep) is deferred until the data shows a need.

Deadline to keep in mind: Wrapped 2027 needs the full year, so steps 1–2 had to be live before 2027-01-01 (done: live since 2026-12-20).

## 1. Basic tracking
- [x] 1a. Schema and DAO: `press.released_at`, `Press.id`/`releasedAt`, `PressDAO.markReleased` (#135)
- [x] 1b. Application logic: keep the press id on `Presser` when the press is created; `PressHistoryObserver.released()`/`disconnected()` call `markReleased` (#136)
- [x] 1c. Handle a release that arrives before the async insert has returned an id (wait on the insert, or record the release time and apply it later). `Presser` privately holds the insert's `Deferred<Int>` (`trackOpenPress`/`takeOpenPressId`); closing captures the time, then awaits the id. Press time is also captured on the server (`createPressAtTime`) so a slow insert can't land after the release (#136)

## 2. JVM shutdown
- [x] Shutdown hook closes every open press with the shutdown time, before the press-history thread pool stops. `PressHistoryObserver` tracks open presses in a map (#137); the hook sets a shutting-down flag under a write lock (press/release submit to the pool under the read lock), waits up to 5s for in-flight inserts and releases, then closes the rest itself. Presses arriving after the flag aren't recorded
- [x] Log when the hook starts and finishes (with elapsed time), the number of open presses, and for each one: id, contact id, remote, press time and whether it was closed. Log failures with the exception. Log presses whose insert hadn't returned an id yet, since those can't be closed

## 3. Startup sweep (deferred)
Not building this unless step 4 shows a need. The sweep would only log presses left open by the previous run and leave `released_at` NULL (the real end time is unknown), so the data is the same without it, and the rows can be queried at any time.

- [x] Restart the service after a crash: `Restart=on-failure` in both systemd units (#139)
- Presses can still end up with no release time when:
  - the process dies without running the shutdown hook (`kill -9`, out of memory, JVM crash, power loss). This is the only case the sweep was meant for
  - the database is unavailable when the release is written (not retried)
  - the shutdown hook can't close the press, e.g. its insert hasn't returned an id (logged)
- Accepted impact: today's total (step 5) and Wrapped (step 6) come out slightly low
- If we do build it: search from the previous run's start rather than a fixed hour, so long presses aren't missed. That needs a record of server runs, e.g. a `server_run` table. The existing `idx_press_time` index is enough

## 4. Watch prod data
Count only presses after 2026-12-21 22:58 EST, when each finger got its own press (#148, see `multi-touch-press-plan.md`). Before that, two fingers on the button left presses open or cut their durations short.

- [x] First check (done 2026-12-23: basically working since the multi-touch fixes went live on 2026-12-21): share of presses with no release time, duration distribution, outliers (e.g., presses lasting hours)
- [ ] Compare presses with no release time against restarts and the "Shutdown finished" lines in the server's journal. Clustered around crashes: reconsider step 3. Spread out: look at release handling or the client instead
- [ ] Add observability or error handling only where the data shows it's needed

## 5. UI timer
- [x] Server keeps today's press time per person in memory (`DailyPressTimeService`). Two fingers count once, and so do two tabs of someone signed in (signed-out people are tracked per connection), a press held across midnight is split, and today's time is reloaded from `press` after a restart
- [ ] After a few days in production, compare the "Final press time for" log line for each day with `press` (`PressDAO.pressMillisByPersonSince` has the query; also cap it at the end of the day). "Press time today" is logged every minute while it changes
- [ ] Server sends today's total and the number of people pressing in a backward-compatible protocol message
- [ ] Client counts up between updates by adding the number of people pressing × elapsed time each frame, then corrects to the server's total on each update
- [ ] Test locally: many pressers, flaky network or reconnects, tab in the background, server restart, rollover at midnight

## 6. Wrapped 2027
- [ ] Add total press time (and maybe the longest single press) to Wrapped, counting only rows from after the cutoff
- [ ] Decide how presses with no release time count (skip them, or cap their duration)
- [ ] Ship before 2027-12-31
