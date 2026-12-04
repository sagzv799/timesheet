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
only under the `local` profile (Compose turns it on). It's a Flyway *repeatable* script rather than a
numbered one, so it always runs after the real migrations and never blocks a future `V3`. Every insert
skips existing rows, so it's safe to run twice. Tests and AWS don't have `db/seed` on Flyway's path.
