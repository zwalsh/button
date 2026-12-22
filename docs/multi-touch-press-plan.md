# Track each finger's press separately

Status: done. All four PRs went live on 2026-12-21: PR 1 (#143), PR 2 (#145), PR 3 (#147) and PR 4 (#148, live at 22:58 EST).

Checked in production from an iPhone: overlapping presses each get their own `released_at` in either release order, and the live count stays at 1 until the last finger lifts. Before PR 3, 45,000 of 83,915 presses since 22:10 EST that night ended the moment the next one began. Not tested on a real Android phone.

Bug: `PressHistoryObserver.openPresses` holds one press per connection. With two fingers down, the second press overwrites the first, which then never gets a `released_at`, and the first finger up closes the second press too early. In a production session on 2026-12-21, 283 of 1,723 presses were left open this way.

Goal: two thumbs from one person are one presser but two presses, each with its own correct `released_at`.

## PR 1: Quick fix, server only
- In `PressHistoryObserver.pressed()`, if this presser already has an open press, close it at the new press's start time.
- Tests: A down, B down, A up, B up leaves no open rows. Also cover a slow insert, a disconnect and shutdown.
- Known limits until PR 3: durations can be short, and the first thumb up still drops you from the live count.

## PR 2: Client reports every way a press ends
- New `pressTracker.js` keeps the set of `pointerId`s that are down, and ends each one exactly once.
- End a press on `pointerup`, `pointercancel` or `lostpointercapture`, or when the page is hidden.
- Call `setPointerCapture` on press, so letting go of a mouse outside the button still counts.
- `fireworks.js` uses the same tracker, so fireworks stop only when the last finger lifts.

## PR 3: Server accepts `pointerId` (deploy before PR 4)
- Add optional `pointerId: Long?` to `PressStateChanged`. It must ship first: today's server disconnects clients that send unknown fields.
- `Presser` owns the open presses: one list, oldest first, for messages with and without a `pointerId`. It is the only place that matches releases to presses.
- `PresserObserver.pressed/released` also receive a press key. `PressHistoryObserver` stores open presses per presser and key.
- `PresserManager` and `DailyStatsService` remove a person only when their last press ends. Every press still counts in the total.
- Same `pointerId` pressed twice: the first release was lost, so close the old press at the new start time and log a warning.
- Release with no matching press (e.g. after a reconnect): ignore it. Disconnect and shutdown close every open press.
- Cap open presses per connection at 20, closing the oldest, so a bad client can't grow memory.
- No `pointerId`: a release closes the newest press. With alternating thumbs this swaps the two end times, but their total is right.
- Tradeoff: if an old page loses a release, that person shows as pressing until they disconnect. Reloading fixes it.

## PR 4: Client sends `pointerId`
- `sendPressing(pointerId)` and `sendReleased(pointerId)`; update the client tests and protocol docs.
- If we roll back past PR 3, open pages would be disconnected on each press until reloaded, so roll back PR 4 first.

## Automated tests
- Server: JSON with and without `pointerId`, mixed clients, both release orders, and one real-WebSocket two-finger test. Client: Vitest for the tracker.

## Agentic QA, before merging PR 1, PR 2 and PR 4
- Setup: run locally on a new `button_qa` database with no Twilio settings, so no real texts. Never run QA on production or `testbutton`.
- I drive Chromium with Playwright, using raw touch events for multi-touch, with a second browser watching the live count.
- After each case, compare messages sent, database rows, both screens and server logs. Save a pass/fail report with screenshots.
- Fingers: single tap; 10s hold; A/B up in either order; three fingers; hold one and tap with another; 100 fast alternating taps.
- Interruptions: `pointercancel` on one of two fingers; slide off and release; tab hidden, reloaded or closed mid-press.
- Mouse: release outside the button or window; right-click; drag on image-shaped buttons.
- Network: connection frozen for 40s mid-press; server restarted mid-press; finger held through a reconnect, then released.
- People: two people with two fingers each; one person in two tabs; anonymous and signed-in; an old page against the new server.
- Pages: normal button, Christmas tree and fireworks, at phone and desktop sizes. Check the pressed look with one thumb still down.
- You, on a real iPhone and Android: two thumbs, app switch, notification pull-down, screen lock. Chromium can't stand in for these.

## Rollout
- Ship PR 1 right away and the rest before January 1. After each deploy, check production read-only for open rows, and I'll ask before any live test, since it can text people.
- `press-duration-plan.md` starts the December 27 check from PR 4's deploy time, because durations before that were often cut short. Leave the 283 stuck rows from before PR 1 as they are.
- Not included: the 30+ extra seconds after a network loss, and re-sending a held press after a reconnect.

## Decided: press time is per person
- Today's total and Wrapped count the time a person has at least one press open. Two overlapping 1-second presses never add up to 2 seconds.
- Each press row still keeps its own true duration, so totals must merge a person's overlapping presses, not sum `released_at - time`.
- Live timer (step 5 of `press-duration-plan.md`): pressers × elapsed time already does this, since two fingers are one presser. One person in two tabs counts as two pressers, so step 5 needs to handle that.
- Wrapped (step 6): merge overlapping presses per contact, e.g. with Postgres `range_agg`.
