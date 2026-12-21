# Press duration tracking plan

Goal: track total press time alongside press count, show today's total as a live timer in the UI, and add it to Wrapped for 2027.

Next up: 3 (startup sweep).

Deadline to keep in mind: Wrapped 2027 needs the full year, so steps 1–3 should be live before 2027-01-01.

## 1. Basic tracking
- [x] 1a. Schema and DAO: `press.released_at`, `Press.id`/`releasedAt`, `PressDAO.markReleased` (#135)
- [x] 1b. Application logic: keep the press id on `Presser` when the press is created; `PressHistoryObserver.released()`/`disconnected()` call `markReleased` (#136)
- [x] 1c. Handle a release that arrives before the async insert has returned an id (wait on the insert, or record the release time and apply it later). `Presser` privately holds the insert's `Deferred<Int>` (`trackOpenPress`/`takeOpenPressId`); closing captures the time, then awaits the id. Press time is also captured on the server (`createPressAtTime`) so a slow insert can't land after the release (#136)

## 2. JVM shutdown
- [x] Shutdown hook closes every open press with the shutdown time, before the press-history thread pool stops. `PressHistoryObserver` tracks open presses in a map (#137); the hook sets a shutting-down flag under a write lock (press/release submit to the pool under the read lock), waits up to 5s for in-flight inserts and releases, then closes the rest itself. Presses arriving after the flag aren't recorded
- [x] Log when the hook starts and finishes (with elapsed time), the number of open presses, and for each one: id, contact id, remote, press time and whether it was closed. Log failures with the exception. Log presses whose insert hadn't returned an id yet, since those can't be closed

## 3. Startup sweep
- [ ] On startup, find presses with NULL `released_at` from the last hour (these were lost to a crash or `kill -9`); systemd restarts the service quickly, so an hour is plenty
- [ ] Index choice: the one-hour lookback is already cheap on the existing `idx_press_time` index (it scans one hour of presses and checks each for NULL). A partial index `on press(time) where released_at is null` would let the sweep drop the lookback, but legacy rows are all NULL, so the index would start with millions of rows unless its predicate also has a constant `time >= <cutoff>`
- [ ] Log the count plus, for each dropped press: id, contact id, remote, press time and age at startup. Also log the server's start time and whether the previous run's shutdown hook logged completion, so we can tell a crash apart from a clean shutdown that missed rows
- [ ] Decide whether to leave them NULL or close them
- [ ] Note: `button` and `testbutton` must each sweep only their own DB

## 4. Watch prod data
- [ ] Check after a few weeks: share of presses with no release time, duration distribution, outliers (e.g., presses lasting hours)
- [ ] Add observability or error handling only where the data shows it's needed

## 5. UI timer
- [ ] Server keeps today's total press time in memory (like `DailyStatsService`) and sends it in a backward-compatible protocol message
- [ ] Client counts up between updates by adding concurrent presser count × elapsed time each frame, then corrects to the server's total on each update
- [ ] Test locally: many pressers, flaky network or reconnects, tab in the background, server restart, rollover at midnight

## 6. Wrapped 2027
- [ ] Add total press time (and maybe the longest single press) to Wrapped, counting only rows from after the cutoff
- [ ] Decide how presses with no release time count (skip them, or cap their duration)
- [ ] Ship before 2027-12-31
