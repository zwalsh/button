# Plan: Phone Number Verification via Magic Link

## Goal

Require proof of phone number ownership before a signup can receive real notifications. A contact
is created `verified = false`; clicking a magic link sent to the number they entered is what flips
it to `verified = true`. This replaces "type any number in and start getting texted" with "you can
only get texted at a number you can prove you control" — closing the gap `PhoneController.kt:56`'s
TODO already calls out, and giving a real, general answer to the `Test`-signup abuse pattern that
PR #130's name-based shadowban only patches around.

`verified` and `active` are deliberately separate columns with separate meanings:

- **`active`** — admin control. An admin can deactivate a contact at any time to stop notifications,
  independent of whether they ever verified.
- **`verified`** — ownership proof. Set once, the first time a contact successfully consumes a
  magic link for their own number. Never flips back to `false` automatically.

Keeping them separate avoids the edge case a single reused `active` column would create: an admin
deactivating a contact, followed by an old (still-unexpired) magic link being replayed and silently
reactivating them. With `verified` as its own column, a replayed link can only ever re-affirm
`verified = true` — it can never touch `active`, so it can never undo an admin's deactivation.

## Flow

1. `POST /phone/signup` — unchanged validation, but the created contact starts `verified = false`
   (`active` stays `true`, i.e. unchanged default — admins can still deactivate independently).
2. Server sends a text to the number just entered: "Thanks for signing up for texts from The Button! Click to confirm 
   your phone number: `https://button.zachwal.sh/contact?t=<token>`".
3. `GET /phone/postSignup?name=$name` — kept, but the "Congrats" copy is replaced by a page that is
   the same for every valid number (see "Signup page copy" below).
4. Contact clicks the link. `/contact` consumes the token (same lookup `HomeController` already
   does for daily notification links), creates the session, **and marks the contact verified**
   (only if not already verified — this is a one-way flip).
5. They land on their own `/contact` settings page with a "You're confirmed!" toast.

### Repeat signups

Someone who signs up again is probably not getting texts and wants to know why. Today they get a 500
from the unique index on `phone_number` (Sentry KOTLIN-3N), which stays until PR 2 ships.

Instead, text them another magic link. What we send depends on the contact, but the page never does:

| Number | Text |
|---|---|
| New, or existing but unverified | "Click to confirm your phone number: ..." |
| Existing and verified | "You're already signed up for texts from The Button. Manage your settings: ..." |
| Deactivated by an admin, or shadowbanned | Nothing |

- For a verified contact, the link opens `/contact`, where they can see if notifications are off,
  snoozed or in quiet hours. They don't get the "You're confirmed!" toast.
- A repeat signup never changes the existing contact: no rename, no reactivation, and no "new contact"
  text to the admin. Anyone can submit the form with someone else's number.
- Don't say "that number is already signed up" on the page. It would let anyone check whether a number
  is registered.

### Signup page copy

> **Check your phone**
>
> If you can get texts from us, we just sent you a link to finish signing up or manage your settings.
>
> **Didn't get a text?** If you've ever replied STOP to us, text START to (our number), then sign up
> again.

The STOP hint matters because Twilio normally blocks every text to a number that opted out, including
the magic link. Show it to everyone, since only the person knows whether they sent STOP.

### Limits on link texts

Without limits, anyone could use the form to spam a stranger, or use up `monthlyLimit` and block the
daily notifications. Starting points:

- **Per number:** one link every 10 minutes.
- **Per IP address:** 5 signups an hour.
- **Overall:** 20 link texts a day.

When a limit is hit, send nothing, log it, and show the same page.

## Current State

- `PhoneBookService.register()` (`src/main/kotlin/sh/zachwal/button/phone/PhoneBookService.kt`)
  creates the contact via `ContactDAO.createContact` (schema default `active = true`) and fires a
  fire-and-forget text to `messagingConfig.adminPhone` — never to the contact themselves.
- `contact_token` / `ContactTokenStore` (`src/main/kotlin/sh/zachwal/button/auth/contact/`) already
  mint and check magic-link tokens; `ContactNotifier.linkForContact()` is the existing example of
  building one (`"$link?$TOKEN_PARAMETER=$token"`, `TOKEN_PARAMETER = "t"`).
- `HomeController.checkContactToken()` is the only place a token is currently consumed today —
  it reads `t` off `GET /` and calls `sessionService.createContactSession(call, contactId)`.
- `/contact` (`ContactController.contactSettings()`) is gated behind `contactRoute`, i.e. requires
  a session to already exist — it does not itself consume a token today.
- `ControlledContactMessagingService.sendMessage()` (`src/main/kotlin/sh/zachwal/button/sms/`) is
  the required path for all contact-facing texts per this repo's guardrails, and it explicitly
  **refuses to send to an inactive contact** (`if (contact.active.not()) return MessageFailed(...)`)
  — this check is about `active`, not `verified`, and does not change; see below for why the
  verification text still needs its own path.

## Architecture

This is implemented as a stack of PRs, each independently mergeable and reviewable. Later PRs build
on earlier ones but the split lets each land with focused tests and a small diff.

### PR 1 — Add `verified` column (done, #132)

- New Liquibase migration adding `verified boolean not null default true` to the contact table.
  Default `true` for existing rows: every contact in the DB today was created before this flow
  existed, so treat them as grandfathered/already-trusted rather than retroactively locking out
  real, already-engaged contacts.
- Add `verified` to `Contact` (or equivalent model), `ContactDAO` (create/read/update), and any
  serialization touched by the admin contact page.
- Add `ContactDAO.updateContactVerified(contactId, verified: Boolean)` (mirrors the existing
  `updateContactStatus` for `active`).
- No behavior change yet — new signups still default `verified = true` via the same column
  default until PR 2 changes `PhoneBookService` to set it explicitly. This keeps PR 1 a pure,
  low-risk schema change.
- Tests: DAO integration test for the new column default and the update method.

### PR 2 — Magic link sets `verified = true`

- `PhoneBookService.register()` creates the contact with `verified = false` explicitly (instead of
  relying on the column default, since new signups should *not* inherit the "grandfathered" default
  from PR 1 — only pre-existing rows get that).
- Add a verification-send method to `ControlledContactMessagingService`
  (e.g. `sendVerification(contact, body)`) that texts the contact directly. This still needs its
  own path rather than reusing `sendMessage()`, for the same reason as before:

  #### The verification text can't go through the normal `active`-gated path

  `ControlledContactMessagingService.sendMessage()`'s active-gate exists to stop texting people an
  admin has deactivated — that's still correct and unrelated to verification. The verification
  send doesn't need to bypass anything active-related (a freshly-signed-up contact is `active =
  true` by default) — it just needs to not depend on `verified`, since the whole point is texting
  an unverified contact. Route it through `MessagingService` directly (the same low-level sender
  `PhoneBookService` already uses for the admin notification) but **still record to
  `SentMessageDAO`** so it counts against `messagingConfig.monthlyLimit` like every other outbound
  text. Don't build a second, ungated messaging service — add the narrow method described above
  that keeps budget counting and `sent_message` bookkeeping but doesn't require `verified = true`.

  The shadowban logic for "Test" contacts must be unchanged.

- Repeat signups follow the table above. Insert first and handle the unique violation, rather than
  checking for the number first, so a double-submitted form is covered too. The closed PR #153
  (branch `handle-duplicate-signup`) has this and its tests: `findContactByPhoneNumber`, plus a
  `register` that returns the existing contact unchanged.
- Enforce the limits above. `sent_message` doesn't record what kind of text was sent, so add a column
  for that; otherwise a daily notification would count toward the 10-minute limit. Only count texts
  Twilio accepted, so that someone who was blocked by STOP can text START and retry right away. Before
  relying on the per-IP limit, check that nginx overwrites `X-Forwarded-For` rather than appending to
  it, or clients could fake their address.
- Send the text in the background, and log failures instead of letting them reach the page. Twilio
  rejects a text to an opted-out number (error 21610), and neither an error page nor a slower
  response should give that away.

- Token consumption moves (or is shared) onto `/contact`:

  `checkContactToken()` today only exists on `HomeController`'s `GET /`. `ContactController`'s
  `/contact` route needs the same "read `t`, look up contact, create session" logic before its
  `contactRoute` session gate runs, plus one line: on a successful token lookup where the contact
  is not yet verified, call `contactDAO.updateContactVerified(contactId, true)`. Extract the shared
  lookup+session-creation step (e.g. onto `ContactTokenStore`) so `HomeController` and
  `ContactController` call the same code instead of duplicating it.

  ^^ Human note — the `contactRoute` auth may make this difficult, we might need a separate route
  that is not `contactRoute`-gated to redirect through.

- `/phone/postSignup` stays, copy changes: no routing change needed, same `GET
  /phone/postSignup?name=$name` page, same "PRESS" link. The body text becomes the copy above. The
  START hint needs our phone number, which the app doesn't know today (it only has
  `messagingServiceSid`), so add it to the config and to `~/button.env`.
- Welcome toast reuses the existing `/contact` toast mechanism: same pattern as `?saved=true` →
  `savedAlert()`, add `?confirmed=true` (or similar) after the token-driven redirect, render a
  "You're confirmed!" variant of the same dismissible Bootstrap toast already wired up via
  `/static/src/contact/toast.js`. No new UI component.
- Tests: MockK coverage for the new `PhoneBookService` default-unverified behavior and the
  verification send; `withContactTestApp` HTTP-layer test for `/contact` token consumption +
  verification flip + toast. Also cover each row of the repeat signup table, each limit, and that
  the page is identical in every case, including when Twilio rejects the text.
- Check by hand with a real phone: reply STOP, sign up, text START, then sign up again.

### PR 3 — Filter on `verified && active` in contact messaging

- `ControlledContactMessagingService.sendMessage()`'s existing active-gate becomes an
  active-and-verified gate: `if (contact.active.not() || contact.verified.not()) return
  MessageFailed(...)`. Whatever daily-notification query/filter selects "which contacts get
  texted" also picks up the `verified = true` condition alongside `active = true`.
- This is the PR that actually starts enforcing the new signal — PRs 1 and 2 just create and set
  the column. Land it once PR 2 has had a chance to prove out the flip in practice, if a staged
  rollout is preferred; otherwise it can follow directly.
- Tests: unit test that `sendMessage()` refuses an active-but-unverified contact, in addition to
  the existing active-but-inactive case.

### PR 4 — Show verified status on the admin contact page

- Add a `verified` column/badge to the admin contact list/detail view (wherever `active` status is
  currently shown), so admins can see at a glance which contacts have proven ownership vs. which
  are still pending (or grandfathered).
- No new admin action to toggle `verified` manually is planned — it's a system-derived signal, not
  an admin lever, unless a future need for one comes up.
- Tests: HTTP-layer test asserting the verified badge renders per contact state.

## Relationship to PR #130 (`shadowban-test-signups`)

Complementary, not superseded. #130 stops today's specific `"Test"`-named abuse from ever consuming
a `sent_message` slot pointlessly by deactivating on creation (i.e. it already acts on `active`).
This plan adds a second, independent signal — `verified` — so that even a signup that isn't caught
by the name filter, and is therefore left `active = true`, still can't receive real notifications
without someone actually clicking a link sent to that number. Keep both; they compose via PR 3's
`active && verified` gate.

## Out of Scope

- Detecting STOP and START ourselves, such as with a Twilio webhook. The hint on the page is enough
  for now.
- One-time-use verification tokens (today's `contact_token` rows are reusable until their 30-day
  expiration, same as notification links). No longer a reactivation risk now that `verified` is its
  own one-way-flip column separate from `active` — a replayed link can only re-affirm `verified`,
  never touch `active` — but still worth tightening eventually for general token hygiene.
- Admin UI to manually toggle `verified` — see PR 4 notes above.
