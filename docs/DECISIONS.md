# Decisions

A running log of choices and why. The README will summarise these at the end.

## Stack

- **Spring Boot 4.2 on Java 21, built with Maven.** Mature security and OIDC support, Flyway, and
  Testcontainers all work out of the box.
- **React + Vite + TypeScript** for the UI. Linting is oxlint (what the Vite template ships with now);
  tests are Vitest + Testing Library.
- **Postgres 17** everywhere: Docker Compose locally, a real container in tests, RDS in AWS. Same database
  in all three places means no "works on H2" surprises.

## One deployable

Maven builds the React app (with a pinned Node, so nobody needs Node installed to package it) and puts it
inside the Spring Boot jar. Spring serves the page and the API from the same origin.

- No CORS setup, and the session cookie just works.
- One container to build, ship and roll back.
- Deep links (`/weeks/2026-12-07`) fall back to `index.html`, but `/api`, `/actuator` and the sign-in
  paths never do: an unknown API path must stay a 404, not quietly return HTML.
- Hashed assets under `/assets` are cached for a year; `index.html` is `no-cache` so a new release shows
  up on the next page load.

For day-to-day frontend work, `npm run dev` runs Vite on :5173 and forwards backend paths to :8080.

## Schema ownership

Flyway owns every table, including Spring Session's (`V1__spring_session.sql`). Hibernate is set to
`validate` only, so it can never change the schema behind our backs.

## Security baseline (until Phase 2)

Health check and static files are public. Anything under `/api` or other actuator endpoints needs a
signed-in user, and an API call that isn't signed in gets a plain `401`, never a redirect to a login page
(a redirect is useless to `fetch`).

## Tests in the image build

The Docker build packages but doesn't run tests: the tests need Docker themselves (Testcontainers), and
CI already runs them before it builds the image.

## Data model (Phase 1)

- **Minutes, not hours.** Entries store whole minutes; hours only appear in display and export
  (two decimals, computed exactly). Totals can never drift from floating-point sums.
- **Calendar dates, not timestamps.** `work_date` has no time zone: Tuesday's hours are Tuesday's.
- **Duration only.** No start/end times on entries. People bill by duration; the timer is a convenience
  that produces a duration.
- **Week status is its own row** (`timesheets`). Entries carry no status; whether one can change comes
  from its week and the period lock.
- **The database enforces what it can on its own:** 15-minute multiples, a task belonging to its
  entry's project (a two-column foreign key), weeks starting on Monday, one timesheet per person per
  week, one timer per person, a single lock row.
- **Nothing an entry points at is deleted.** Users are deactivated, projects and tasks archived. Archiving
  a project hides all its tasks from the picker too.
- **Links are plain id fields, not JPA relationships.** No lazy loading surprises, and each feature
  package stays independent.

## Audit trail

Every change is written to `audit_log` (who, what, before and after as JSON) in the same transaction as
the change, so there's never a change without its record or a record without its change.

Deleting an entry really deletes the row; the full row lives on in the audit log. A "deleted" flag would
mean every query in the app has to remember to filter it out, and forgetting once is a billing bug.

The log is append-only in the database itself: a trigger rejects UPDATE and DELETE, even from the app's
own user. In Java, the audit repository has no update or delete methods.

The `AuditLog` service only runs inside the caller's transaction (`Propagation.MANDATORY`) and fails
outright without one, so no code path can save a change without its audit row or the other way round.
It stores a fixed snapshot record per entity type, not the entity itself, so what gets logged doesn't
change by accident when someone adds a field.

Caveat: the trigger doesn't stop `TRUNCATE` or a table owner dropping it. In AWS (Phase 3) the app
connects as a database user that doesn't own the tables, so it can't do either.

## Entering time

- **15-minute increments, rounded up.** A started quarter is a billed quarter, and a 5-minute call
  doesn't vanish. Rounding is done when the duration is parsed, so stored values are always clean.
- **A bare number means hours** (`8` is 8 hours), since that's how people talk about timesheets.
  `90` is therefore rejected as more than 24 hours rather than silently read as 90 minutes. Also
  accepted: `1.5`, `1:30`, `90m`, `1h30m`.
- **One entry is at most 24 hours**, and (from Phase 4) so is one person's day in total.

## Who can change an entry

One class, `EditPolicy`, decides. Checked in order:

1. **Ownership.** Members change only their own entries. Admins can change anyone's, to fix mistakes,
   but only where the owner still could. Every admin change is audited with the admin as the actor.
2. **Period lock.** Nothing on or before the "books closed through" date changes, for anyone. This is
   checked before the week's status because it's the permanent reason: telling someone "your week is
   submitted" invites a reopen request that wouldn't help.
3. **Submitted week.** Frozen until an admin reopens it.

Moving an entry to another date needs both dates to be editable. Otherwise moving an entry out of a
submitted week would be a back door for deleting from it.

## Sample data

Local runs get a few people, projects and two weeks of entries from `db/seed/R__dev_seed.sql`, loaded
only under the `seed` profile (Compose turns it on). It's a Flyway *repeatable* script rather than a
numbered one, so it always runs after the real migrations and never blocks a future `V3`. Every insert
skips existing rows, so it's safe to run twice. Tests and AWS don't have `db/seed` on Flyway's path.

## Sign-in

- **OpenID Connect, run entirely by the backend.** Spring does the exchange with the provider and gives
  the browser a session cookie it can't read from JavaScript. No tokens in the browser, no token
  storage to get wrong. The app and the page share one origin, so the cookie just works.
- **Google Workspace in AWS, Keycloak locally.** Keycloak runs in Compose with ready-made test users, so
  the one-command run needs no real accounts. The frontend only ever links to `/login`, which sends
  people to whichever provider the environment uses.
- **Who gets in is one plain-Java class, `SignInPolicy`:** a trusted issuer (exact match), a verified
  email, a company email domain (exact match, no subdomains). For Google it also requires the `hd`
  claim: anyone can make a personal Google account with a company address as its email, and Google
  marks that email verified; only `hd` proves the company's Workspace manages the account.
- **PKCE on every sign-in**, even with a client secret, plus Spring's `state` and `nonce`.
- **Refusals come back as a short code** (`/?signin_error=domain_not_allowed`). Only our own codes pass
  through; provider error text never reaches the URL.
- **Locally, Keycloak's endpoints are listed one by one** instead of using `issuer-uri`: the browser
  reaches Keycloak at `localhost:8081`, the app container at `keycloak:8080`, and `issuer-uri` would
  look everything up at the browser's address. Keycloak's public address is pinned so tokens name the
  same issuer either way, and `SignInPolicy` still checks it.
- **Profiles:** `local` is local sign-in (also used by tests), `seed` is the sample data, `aws` will be
  Google. Compose runs `local,seed`.

## Accounts

- **Created at first sign-in**, so there's no separate invite step: if the company's Workspace says
  you're staff, you can log time. Audited with no actor (the system did it).
- **Matched by issuer + subject, never by email alone.** If an email already belongs to a different
  identity, the sign-in is refused (`account_conflict`) and an admin sorts it out. Linking by email
  would hand an account to whoever controls that address at another provider.
- **First admins come from config** (`app.auth.admin-emails`). Promote only: taking an email off the
  list doesn't demote anyone, because admins can also be appointed in the app.
- **Deactivated users are refused at sign-in.**
- **The session carries our user id and role** (`AppUser`), so API code doesn't look the user up on
  every request. A role change takes effect at the next sign-in; deactivating someone will also end
  their sessions (Phase 6).

## Sessions, CSRF and logout

- **Sessions live in Postgres** (Spring Session JDBC), so a deploy or a second container doesn't log
  anyone out. Cookie `TIMESHEET_SESSION`: `HttpOnly`, `SameSite=Lax`, `Secure` in AWS. Lax rather than
  Strict because the redirect back from the sign-in provider has to carry it.
- **8-hour idle timeout.** A timesheet tab stays open all day and a running timer shouldn't sign you
  out; the cost is a longer window for an unattended, unlocked machine.
- **No saved requests.** Spring would otherwise create a session row for every signed-out API call so
  it could replay it after sign-in. Sign-in always lands on `/`, so there's nothing to replay.
- **CSRF for a single-page app:** Spring writes a token to the `XSRF-TOKEN` cookie (readable by the
  page) on every response, and every POST/PUT/PATCH/DELETE must echo it in `X-XSRF-TOKEN`. Another site
  can make the browser send our cookies but can't read them, so it can't forge the header. Logout is
  a POST and needs the token too, so a hidden form elsewhere can't log you out.
- **Logout** ends our session and answers `{"redirectUrl": ...}` instead of redirecting, because the
  page calls it with `fetch`, which can't follow a redirect to another origin. Locally that URL is
  Keycloak's logout page, so its session ends too; otherwise the next `/login` would silently sign the
  same person back in. Google has no such page, so in AWS logout ends only our session.

## Roles and API errors

- **Two roles, checked by URL:** everything under `/api` needs `MEMBER` (everyone signed in has it);
  `/api/admin/**` and actuator endpoints other than health/info need `ADMIN`. A rule by path is easy
  to see in one place and hard to forget on a new endpoint. Finer checks (whose entry is this?) live in
  `EditPolicy`, not in annotations.
- **Errors are `application/problem+json`** (RFC 9457) with a `code` the frontend branches on:
  `signed_out` (401: go to `/login`), `csrf` (403: reload the page), `forbidden` (403). Phase 4 uses the
  same shape for validation and business-rule errors.
- **`/api/me` answers from the session**, no database read: who you are, your role, your id.
- **Sessions outlive deploys**, so the session principal (`AppUser`) is stored serialized in Postgres.
  Changes to it must stay serialization-compatible (adding a field is fine; renaming or removing isn't),
  or every open session breaks on the next deploy.
