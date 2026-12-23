# Stuck press investigation

Status: updated on 2026-12-23. There are two separate problems:

1. **A press stayed open until the page was reloaded.** Likely cause: iOS never told the page the finger lifted (a guess, not confirmed). The page now has a safety net for it.
2. **The live count can be wrong for up to about 10 seconds.** This is a confirmed bug in our server, found while testing the first one. No fix is written.

## 1. The press that stayed open

### What happened
On 2026-12-21, mashing the button with about three fingers left the server counting a press nobody was holding. Reloading the page cleared it. The phone was an iPhone on iOS 27.2.1, using Chrome (which is WebKit on iOS).

### Evidence from production
- Press row 4894832 started at 23:12:31 EST and closed at 23:14:26, when the reload closed the connection: 1m55s. Another finger landed 1 ms after it.
- The other 1,632 presses on that connection closed normally. 1,084 of them started while this one was stuck.
- The server logged no warnings or errors, including no "pressed again without a release".
- Nobody else was pressing at the time.
- This was the only press stuck like this among about 5,000 between 22:58, when the client began sending `pointerId`, and the check at about 23:40.

### Likely cause
The page never sent the release. The server handles each connection's messages in order, and I found no path that loses one. It doesn't log individual messages, so this can't be proved from the logs.

Flutter reports that WebKit on iOS 27 can stop sending pointer events for a touch, with neither `pointerup` nor `pointercancel`: [issue](https://github.com/flutter/flutter/issues/188781), [fix](https://flutter.googlesource.com/mirrors/flutter/+/b4f79899379349bd12b9bc3ca0c70ed9bea18e65). `pressTracker.js` relies on pointer events, so that touch would count as down until a reload.

Reasons for doubt:
- Flutter saw this when someone long-pressed and dragged the cursor in a text field, and iOS took over the touch. We have no text field, so mashing as a trigger is a guess.
- The button sets `touch-action: none` and turns off text selection, which should make a takeover less likely.
- It hasn't been reproduced on a real iPhone. The stress test below used Chromium, so it can't rule out our code mishandling iOS's events.

### Safety net
In `frontend/src/main/js/pressTracker.js`:
- On `touchend` and `touchcancel`, if `event.touches` (the browser's list of fingers on the screen) is empty, end any touch press still open. This works in every browser and whatever the reason the release was missed.
- Send Sentry a warning for each press ended this way, with how long it was held.
- Tests in `pressTracker.test.js` simulate a missed release. They show what happens if a browser drops one, not that it does.

Limits:
- A stuck press lasts until every finger is up. If the last lift sends no touch event, it lasts until the next tap ends.
- It does nothing if the browser also keeps the lifted finger in `event.touches`.

Rejected: comparing each `Touch.identifier` with our `pointerId`s, on iOS only, to end a stuck press while other fingers are down. If the ids ever stopped matching, lifting one finger would end the presses of fingers still held.

### Next steps
- Watch Sentry for "Ended a touch press with no pointerup". Reports mean browsers really do miss releases. A stuck press with no report means the cause, or our trust in `event.touches`, is wrong.
- Look for long presses in production. (Mashing a phone against a local server with the safety net on 2026-12-23 left none stuck in 1,140 presses. At one in 5,000, that proves little.)

```sql
select id, time, released_at - time as held
from press
where time > now() - interval '1 hour'
  and coalesce(released_at, now()) - time > interval '5 seconds'
order by time;
```

## 2. The live count sent out of order

### What happens
When people press or release at nearly the same moment, a screen can receive `CurrentCount` 0 and then an outdated 1. It shows 1 with nobody pressing until the next snapshot, which goes out every 10 seconds.

This isn't what caused problem 1. It needs at least two people, it corrects itself, and the press rows close properly.

### Evidence
Local stress test with the `button-qa` skill: each person taps three fingers at random in bursts, then lifts them all, and a separate watcher should see 0.

| Run | Bursts | Count stuck |
| --- | --- | --- |
| 3 people, 150 events each per burst | 13 | 1 |
| 3 people, 60 events each per burst | 40 | 2 (cleared by a snapshot after 2.1s and 1.6s) |
| 1 person, 60 events per burst | 44 | 0 |

In the first run, all 2,948 presses were sent, released and closed in the database. In both timed cases, the last counts received were 0, then 1, about 1 ms apart.

### Cause
`PresserManager.sendCurrentCount()` reads the size of `currentlyPressing`, then sends it to everyone. Each connection runs this in its own coroutine, so one can read 1, another can read and send 0, and then the first sends its old 1.

A related risk, not seen in the test: `Presser.dropLatestChannel` holds 10 messages and drops the newest when full, so the final count could be dropped too.

### Possible fix
- In `PresserManager`, make changing `currentlyPressing`, reading the count and queuing the messages one step, for example with a coroutine `Mutex`. The channels never suspend on send, so the lock would be held briefly. Cover `pressed`, `released`, `disconnected`, `addPresser` and the periodic snapshot.
- Snapshots use a separate channel, so check that an old count can't arrive after a newer snapshot.
- Consider keeping only the latest count instead of dropping it when the buffer is full.
- Write a failing concurrency test in `PresserManagerTest` first, then rerun the stress test with three people.
- Ship it separately from the iOS fix.
