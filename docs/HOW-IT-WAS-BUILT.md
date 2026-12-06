# How it was built

I didn't build this top to bottom in one go. I planned it as a series of small stages, each one ending
with something that worked and had been checked, before starting the next. This is that plan, as it
actually played out: what each stage was for, what went into it, and how I knew it was done.

The order was deliberate. The things that would hurt most to get wrong (the data model, the rules
about who can change what, sign-in) came first, while they were cheap to change. The screens came
after the API they sit on was solid. Nice-to-haves came last, so cutting them would never have left
the core half-finished.

Every stage ended in a pull request that had to pass CI, and from the AWS stage on, most ended in a
tagged release running on AWS. The pull requests
are the same story, one per stage.

---

## Groundwork

*Get an empty app building, running and deploying before writing a single feature.*

- A Spring Boot backend (Java 21, Maven) and a React + TypeScript frontend (Vite), in one repository.
- **One deployable from day one:** Maven builds the React app into the Spring Boot jar, so the page and
  the API come from the same place. Unknown page paths fall back to the React app; unknown API paths
  stay 404s.
- A Docker image and a Compose file with Postgres and a local sign-in server, so `docker compose up`
  was the run command from the start.
- CI on every pull request: backend tests, frontend lint, types, tests and build, and the Docker build.
- A decisions log, started on the first day rather than reconstructed at the end.

**How I checked it:** the build and tests pass in CI; `docker compose up` gives a healthy app.
Pull request #1.

## The data and the rules

*The part that's hardest to change later, so it went first.*

- The schema as Flyway migrations: people, projects, tasks, time entries, weekly timesheets, timers,
  the books-closed date and the audit log. The database itself rejects what it can: time that isn't a
  multiple of 15 minutes, a task that doesn't belong to its project, a second timesheet for a week.
- The rules as plain Java, with no framework, so they're quick to test from every angle: weeks
  (Monday to Sunday), durations (`1.5`, `1:30`, `90m`, rounded up to 15 minutes), and `EditPolicy`,
  the one place that decides whether someone may change time on a given day.
- The audit log: every change, before and after, written in the same transaction as the change, and
  append-only in the database.
- Sample data for local runs.

**How I checked it:** tests against a real Postgres, including inserting bad rows to prove the
database refuses them, rule tests across year ends and week 53, and a test that a rolled-back change
leaves no audit row. #2.

## Signing in

*Before any real data goes in, decide who can see it.*

- OpenID Connect, handled entirely by the backend. The browser gets a session cookie it can't read,
  never a token. Sessions are kept in Postgres, so a deploy doesn't sign anyone out.
- An account is created on first sign-in and matched on the provider's identity, never on email
  alone. The first admins come from configuration.
- CSRF protection for the single-page app, a logout that also ends the provider's session, and two
  roles (member and admin), checked by URL.
- Locally, Keycloak with ready-made test users, so the one-command run needs no real accounts.

**How I checked it:** the full sign-in round trip in a browser, and tests for the cookie flags, CSRF,
refusing outsiders, and API calls getting a 401 instead of a redirect.
#3.

## Shipping to AWS

*Deploy early, while the app is still small, so every later feature ships the same way.*

- Terraform for everything: a VPC, an RDS Postgres database in private subnets, the app on ECS
  Fargate behind a load balancer, and CloudFront in front for HTTPS.
- A release pipeline: push a version tag, and GitHub Actions tests that commit, builds the image,
  applies Terraform and checks the live site reports the new version. GitHub signs in to AWS with
  short-lived tokens; there are no stored keys.
- Sign-in in AWS with an Amazon Cognito user pool that only admins can add people to.

**How I checked it:** the first release, `v0.1.0`, live behind CloudFront, with the database
migrations run on RDS and the smoke test passing.
#4, #5.

## The API

*Everything the screens will need, with the rules enforced on the server.*

- One error format for every endpoint (RFC 9457 problems with a stable `code`). I built this first, so
  everything after it used the same format.
- Projects and tasks; logging, changing and deleting time; a week with its totals; submitting a week,
  and an admin reopening it with a reason. Every change goes through `EditPolicy` and the audit log.
- **Two people at once:** a stale edit is refused rather than silently overwriting, and one person's
  changes happen one at a time, so a submit can't slip in between a check and a save.

**How I checked it:** API tests for every refusal (submitted week, closed books, someone else's
entry, archived project, more than 24 hours in a day), and a concurrency test that fails if the
per-person lock is removed. Released as `v0.2.0`.
#6.

## The week screen

*The screen people use every day, so most of the care went here.*

- A grid of the week (a row per project and task, a column per day) with totals, and a panel for
  adding, changing and deleting entries.
- Quick add: one line, one entry (`acme/dev 1.5 fixed login bug`).
- Keyboard shortcuts: change week, move around the grid, open a cell, `?` for the list.
- Submitting the week, with a confirmation that shows the total and warns about empty weekdays.

**How I checked it:** component tests for the keyboard paths and what can and can't be edited, and
every screen used for real in a browser, which caught focus and timing bugs the tests didn't (each one
became a test). Released as `v0.3.0`.
#7.

## For admins

*What finance needs on a Friday afternoon.*

- An overview of everyone's time for a period, people by weeks, marking who hasn't submitted.
- A CSV export that opens cleanly in Excel and is safe from spreadsheet formula injection.
- Reopening someone's week, closing the books through a date, managing people (roles, deactivating)
  and projects.

**How I checked it:** tests for the totals, the exact CSV output and the closed-books rules, plus a
walk through every admin screen in a browser as an admin. Released as `v0.4.0`.
#8.

## The timer and a polish pass

*Nice-to-haves, only once everything above was done.*

- A running timer in the header that survives reloads and other tabs; stopping it logs the time under
  the same rules as typing it.
- Polish: a title for every page, a skip link, clear focus outlines, plain-English error messages, and
  empty states that say what to do.

**How I checked it:** API and component tests, and the timer used for real in a browser (started,
reloaded, stopped). Released as `v0.5.0`.
#9.

## Finishing

- The README, written around the decisions rather than the file tree.
- A fresh clone of the repository, run with one command into an empty database, to prove it works
  with nothing cached.
- `v1.0.0`, live on AWS.

#10.

---

## What changed along the way

Plans meet reality. These are the places where what I built differs from what I first planned, and why.

- **Google sign-in became Amazon Cognito.** The plan was Google Workspace, but there was no Workspace
  domain to restrict sign-in to, and a Google OAuth client meant a second cloud account and a secret
  copied between them by hand. Cognito speaks the same OpenID Connect, so the app's code didn't
  change, and everything lives in one AWS account.
- **The timer key is `s`, not `t`.** By the time the timer arrived, `t` already meant "this week", and
  people would have learned it.
- **No delete key in the grid.** The plan had one; in the end, deleting happens in the cell's panel
  (Enter on a cell, then Delete), which asks once more. There's no single keystroke that deletes
  billable time.
- **Closing the books doesn't block submitting.** The first plan blocked both. Submitting changes no
  hours, and finance would rather a week be submitted late than never, so only adding, changing and
  deleting time are blocked.
- **"Missing" timesheets don't count weeks before someone joined.** Checking the admin overview in a
  browser showed new people flagged for months before their first sign-in, so the rule changed.
- **Admins can manage people in the app.** The plan only had admin settings for projects and the lock
  date; deactivating someone (and having it take effect immediately) turned out to be essential.
