# Longest press leaderboard

Status: steps 1-6 built and tested locally on 2026-12-29, not deployed. Step 7 is left. Durations and row counts are from production that day.

A public page at `/longest-presses` with each person's best single press: name, duration, date. No login needed.

## What the original query shows
- It returns 568,366 rows and takes 2.8s in production. The time goes on reading and sorting every press since Dec 22, so it gets slower every day.
- The top three people's bests: 45:53, 2:50, 1:43. Only 343 presses lasted a second or more; a typical one is under 0.1s.
- `'2026-12-22'` means midnight UTC, before both fixes that make durations reliable: multi-touch (#148, Dec 21, 22:58 EST) and stuck touch presses (#151, Dec 23, about 16:15 EST). Start at `2026-12-23T21:16Z`, once #151 was live. That time is estimated from its release (21:13:46Z) and the one-minute deploy timer. The numbers above include presses from before this cutoff.
- The 1:55 press in the results is the stuck one from `docs/stuck-press-investigation.md`. It's from before the cutoff, so it won't show.
- The 45:53 is real (confirmed by Zach on 2026-12-30).

## Performance: a partial expression index
- An index on a calculation is an **expression index**; a calculated column is a **generated column**. We only need the index. In Postgres 17, adding the column would rewrite the 764 MB table and block presses meanwhile.
- `create index idx_press_long_duration on press ((released_at - time) desc) include (contact_id, time, released_at) where released_at - time >= interval '1 second'`
- **Partial** (`where`) keeps it to presses of 1s or more. **Covering** (`include`) matters: without it, Postgres ignored the index in testing.
- Tested on a local Postgres 17 with 5.4M made-up rows: 0.7ms with this index, 73ms when Postgres ignored the simpler one. No cache needed.
- Cost: each release also has to update the table's other indexes. 50,000 releases took 309ms instead of 286ms.

## Changes
1. `db/22_add_press_long_duration_index.json` plus its SQL file, added to `changelog.json`. A plain `create index` briefly holds up press writes, but they're queued off the request path, so nobody should notice.
2. `PressDAO.longestPressByContact(since, limit)`: best press per contact, longest first, top 50. The 1-second condition is written into the SQL so it matches the index. Signed-out presses are left out, as in the original query.
3. `LongestPressController` with a plain public route, styled like the leaderboard. Dates are in Eastern time.
4. Durations are rounded to the nearest second as `m:ss` (`45:53`), or `h:mm:ss` from an hour up. Sorting uses the exact time.
5. Link to it from `/leaderboard`, which stays limited to signed-in contacts.
6. Tests: DAO (best per person, cutoff, open and signed-out presses skipped), rounding, and the page loading without a session. Then ktlint and a browser check.
7. After deploy: run `explain analyze` in production to confirm it uses the index.

## Decisions
- Names are visible to anyone with the link. The button page already sends names to signed-out visitors while people press.
- One row per person, not every long press.
- Keep the 45:53 press.
- Inactive contacts can show up, as on the leaderboard.
