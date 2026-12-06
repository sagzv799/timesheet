# Timesheet

A timesheet for a consultancy of about 40 people who bill by the hour: log time against a project and
task, see your week, submit it, and let finance see everyone's time, export it and close the books.

Built to be the thing I'd want open in a tab all day: fast to type into, hard to get wrong, and boring
to run.

**Try it:** `docker compose up --build`, then http://localhost:8080 (more below).

The reasoning behind every choice, in more detail than here, is in [docs/DECISIONS.md](docs/DECISIONS.md),
and how it was built, stage by stage, is in [docs/HOW-IT-WAS-BUILT.md](docs/HOW-IT-WAS-BUILT.md). Diagrams of how it fits together are in
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md), and the API, with sequence diagrams, in [docs/API.md](docs/API.md).

---

## Run it

You need Docker. One command:

```bash
docker compose up --build
```

Open http://localhost:8080 and sign in on the local sign-in page (Keycloak, standing in for the real
provider):

| Username / password | Who | Try |
|---|---|---|
| `alice` / `alice` | Alice Martin, member | Two weeks of sample time; log, edit, submit |
| `bob` / `bob` | Bob Okafor, member | Last week not submitted: shows up as missing for the admin |
| `dana` / `dana` | Dana Reyes, admin | **Admin**: everyone's weeks, CSV export, people, projects, close books |
| `eve` / `eve` | Not part of the company | Refused at sign-in, with an explanation |

`docker compose down -v` starts again from fresh sample data.

### Two minutes with it

![Logging two entries from the keyboard with quick add](docs/guide/quick-add.gif)

**New to it?** [docs/USER-GUIDE.md](docs/USER-GUIDE.md) walks through every screen, for members and
admins, with screenshots and short recordings. Or try it yourself:

1. As Alice, type in the box at the top: `acme/dev 1.5 fixed login bug` and press Enter. Then
   `tue acme/des 2 wireframes`. Projects and tasks match on their first letters; Tab completes.
2. Press `?` for the shortcuts. `[` and `]` change week, arrow keys move around the grid, Enter opens
   a cell to edit or delete what's in it.
3. Press `s` to start the timer, `s` again to stop it: the time lands in the grid.
4. **Submit week…** warns about weekdays with nothing logged, then the week is read-only.
5. Sign in as Dana, open **Admin**: last month shows who hasn't submitted. Click a cell to see that
   week and reopen it; **Export CSV**; **Close books** through the end of last month and watch those
   days lock for everyone.

---

## What it does

| What it needed | What's there |
|---|---|
| Log time against project + task, increments of my choosing | **15 minutes, rounded up.** Typed as `1.5`, `1:30`, `90m` or `2h`; a bare number is hours. One line per entry from the keyboard, or a form. |
| Edit and delete, audit trail my call | Edit and delete anything you can still change. **Every change is in an append-only audit log** with before and after, written in the same transaction. Defended [below](#the-audit-trail). |
| Per-user week view with totals and a submit step | A grid per week (rows are project · task, columns are days) with day, row and project totals. **Submit freezes the week**; only an admin can reopen it, with a reason. |
| Admin sees all users' weeks for a period, exports totals as CSV | An overview of people × weeks for any period up to six months, flagging **missing** timesheets. CSV: one row per week, person and project, ready to pivot. |
| Authentication, explain the trade-offs | **OpenID Connect, handled by the backend**: the browser only ever holds a session cookie. Cognito in AWS, Keycloak locally. [Below](#authentication). |
| *Nice:* keyboard-first entry | Quick add, a grid you can drive with arrows and Enter, `?` for the list. |
| *Nice:* a timer that doesn't lose context | In the header on every page, kept on the server, so reloads and other tabs don't lose it. |
| *Nice:* lock periods so finance can close the books | **Close books through a date**: nothing on or before it changes, admins included. Audited. |
| *Nice:* anything else I'd use | Admins manage people (role, deactivate) and projects in the app; the overview says who to chase; it's deployed for real, with releases by tag. |

---

## What I cut, and what I sweated

### Cut, on purpose

- **Start and end times on entries.** People bill durations. Storing start/end means validating
  overlaps, time zones and midnight for no billing benefit. The timer produces a duration like
  everything else.
- **Rates, amounts and invoices.** Out of scope, and a different product. Projects carry a
  *billable* flag, which is what the export needs.
- **Approval.** Submitting is the commitment; an admin reopening a week (with a reason) covers
  corrections. A separate approve step would be a second Friday chore for someone, with nothing
  downstream that needs it.
- **Per-project access.** With 40 people, anyone can log to any active project. Restricting it is a
  membership table and a screen to maintain it, for a problem nobody described.
- **Configurable week start, multiple time zones, multi-tenancy.** Weeks are Monday to Sunday; dates
  are plain calendar dates.
- **Notifications** (e.g. "you haven't submitted"). The overview shows admins who's missing; nagging
  is a feature to add once people say they want it.
- **Mobile layout beyond "it doesn't break".** Out of scope for now.

### Sweated

- **Money-adjacent correctness.** Minutes stored as integers, never floats; hours computed exactly for
  display and export. A day can't exceed 24 hours in total. The database itself rejects non-15-minute
  values, tasks that don't belong to their project, and second timesheets for the same week.
- **One place that decides who can change what** (`EditPolicy`, plain Java, exhaustively tested):
  your own entries only (admins can fix anyone's), never on or before the lock date, never in a
  submitted week. Moving an entry needs both its old and new day to be changeable; otherwise moving
  it out of a submitted week would be a back door for deleting from it.
- **Two people, or two tabs, at once.** Every write carries the version it was based on; a stale one is
  refused instead of silently overwriting. Each person's writes are serialised, so "submit" can't
  race "add an entry" into a submitted week with an extra hour in it. There's a test that fires them
  concurrently, and fails if the lock is removed.
- **Keyboard flow.** Quick add matches prefixes and refuses to guess when it's ambiguous; the grid is
  one Tab stop; focus goes back where it was when a panel closes; shortcuts never fire while typing.
- **The CSV.** RFC 4180 quoting, a byte-order mark so Excel reads names correctly, and protection
  against *formula injection*: a project named `=HYPERLINK(...)` arrives as text, not as something
  that runs on the finance team's machine.

### How I went about it

I built it in small stages, each ending in something that worked, was tested and was merged, before
starting the next. The parts that are hardest to change later came first: the data model, the rules
for who can change what, and sign-in. Next came deploying to AWS, while the app was still small, so
every feature after that shipped the same way. Then the API, the screens on top of it, the admin
side, and only then the nice-to-haves (the timer, polish), so cutting them would never have left the
core half-done. Each stage is a pull request, and most ended in a tagged release.

A few things changed along the way: Google sign-in became Cognito, the timer moved to `s` because
`t` was taken, and checking the admin screens in a browser changed how "missing" timesheets are
counted. The stage-by-stage story, with what changed and why, is in
[docs/HOW-IT-WAS-BUILT.md](docs/HOW-IT-WAS-BUILT.md).

---

## Where I pushed back on the spec

- **"Edit and delete entries."** Yes, but not in a submitted week or a closed period, and not by
  someone else unless they're an admin. Otherwise "submit" and "close the books" mean nothing.
- **"Lock periods" applies to admins too.** If an admin can still change closed periods, the books
  aren't closed. An admin can move the lock date back, which is audited with a reason, but can't
  quietly edit inside it.
- **"Increments of your choosing"** became *15 minutes, rounded up*. A started quarter is a billed
  quarter, and a 5-minute call doesn't round to nothing. A bare `8` means 8 hours (how people talk),
  so `90` is refused as over a day rather than silently read as minutes.
- **Hard delete, not a "deleted" flag.** See the audit trail, next.
- **"See all users' weeks"** is for admins only. Members can't see each other's time, and the API
  answers "not found" rather than "forbidden" for someone else's entry, so it doesn't confirm it exists.

---

## The audit trail

Every change to an entry, a week, a project, a person or the lock date writes one row to `audit_log`:
who, what, when, and the row **before and after** as JSON.

- **Same transaction, or not at all.** The audit writer refuses to run outside the caller's
  transaction, so there's never a change without its record or a record without its change.
- **Append-only, enforced by the database.** A trigger rejects UPDATE and DELETE on it; in AWS the
  app's own database user only has SELECT and INSERT there, so even a bug in the app can't rewrite
  history, and it can't TRUNCATE either.
- **Deleting an entry really deletes it.** The full row lives on in the audit log. A soft-delete flag
  would mean every query, total and export must remember to filter it out, and forgetting once is a
  billing error. History is the audit log's job, not the live table's.
- **Snapshots, not entities.** Each kind of row logs a fixed record of its fields, so adding a column
  to a table can't change what the audit log stores by accident.
- **Admin actions are logged as the admin**, with the reason for reopens and lock changes.

What's not built is a screen for browsing the log. It's queryable in the database; an admin view of an
entry's history is the obvious next step.

---

## Authentication

**OpenID Connect, with the backend doing all of it** (the "backend for frontend" pattern). Spring
Security does the exchange with the provider and gives the browser a session cookie it can't read.

- **No tokens in the browser**, so there's nothing for a cross-site-scripting bug to steal and no
  token refresh to get wrong. The page and the API share one origin, so there's no CORS either.
- **Sessions in Postgres:** a deploy doesn't sign anyone out. `HttpOnly`, `SameSite=Lax`, `Secure`;
  an 8-hour idle timeout, because a timesheet tab stays open all day.
- **CSRF** with the cookie-to-header pattern; logout is a POST that also ends the provider's session.
- **We store no passwords.** In AWS, sign-in is an **Amazon Cognito** pool that only admins can add
  people to (that's the invite list), with optional authenticator-app two-factor. Locally it's
  **Keycloak** with the test users above. The app code is the same; only configuration differs.
- **Accounts are matched by issuer and subject, never by email alone**, so an address that turns up
  at another provider can't take over an account.
- **Role changes and deactivation take effect immediately**: they end that person's sessions.

**The trade-off:** a dependency on an identity provider, instead of a login form and a password table.
I'd take that every time for an internal tool: no password storage, resets or brute-force protection
to build, and two-factor for free. If the company had Google Workspace, switching to it is
configuration; the code already checks Workspace's domain claim (`hd`) properly.

---

## The data model

```
users ─┬─< time_entries >── tasks >── projects
       ├─< timesheets          (one per person per week: OPEN or SUBMITTED)
       └── timers              (at most one per person)
period_lock                    (a single row: books closed through a date)
audit_log                      (append-only: who, what, before, after)
```

- **An entry is a person, a project, a task, a calendar date, minutes and a note.** No status: whether
  it can change is worked out from its week and the lock date, so there's one source of truth.
- **A week's status is its own row**, created on submit. Most weeks never need one until then.
- **Calendar dates, not timestamps.** Tuesday's hours are Tuesday's wherever you are.
- **Nothing an entry points at is ever deleted.** People are deactivated, projects and tasks archived,
  so old time always has a project and a person to bill.
- **The database enforces what it can on its own**: 15-minute multiples, positive durations, the task
  belonging to the entry's project (a two-column foreign key), Monday week starts, one timesheet per
  week, one timer per person, one lock row.

## The seams in the code

The backend is organised by feature, not by layer:

- **`rules`**: the logic that would hurt to get wrong, as plain Java with no Spring: weeks
  (`WeekMath`), durations (`Durations`) and who may change what (`EditPolicy`). Fast unit tests.
- **`entry`, `timesheet`, `timer`, `project`, `lock`, `user`, `admin`**: one package per feature, each
  with its controller, service and repository. Services own transactions, the per-person lock and the
  audit call; controllers only translate HTTP.
- **`audit`**: the append-only log, callable only inside a transaction.
- **`auth`**: sign-in policy (`SignInPolicy`, plain Java), account provisioning and session details.
- **`api`**: one error shape for everything (RFC 9457 problem JSON with a stable `code`).

Entities link by id, not JPA relationships: no lazy-loading surprises, and features stay independent.
The timer, for example, logs time by calling the same service as typing an entry, so it inherits
every rule rather than repeating them.

The frontend talks to the API only through typed hooks (TanStack Query). Every change says which data
it makes stale, and the screen redraws from the server's answer instead of guessing.

## Tests

About 390 backend and 150 frontend tests, aimed at what would hurt:

- **The rules**: week boundaries (year ends, week 53), every duration format and its refusals, every
  `EditPolicy` path.
- **The API against a real Postgres** (Testcontainers): submit and reopen, lock dates, the 24-hour day,
  stale edits, archived projects, members reaching for other people's data, exact CSV output.
- **Concurrency**: a submit racing an entry, run concurrently; it fails if the per-person lock is taken out.
- **Security**: CSRF, session cookie flags over real HTTP, sign-in policy, the database user's
  permissions (it really can't UPDATE the audit log or TRUNCATE).
- **The screens**: keyboard paths, focus, what is and isn't editable, refusals shown in the server's words.

Every screen was also checked by hand in a browser; that caught things tests didn't (and each became a
test).

```bash
cd backend && ./mvnw verify        # backend, plus the frontend built into the jar (needs Docker)
cd frontend && npm test            # frontend only
```

---

## Deployment

It runs in AWS, defined in Terraform ([infra/](infra/README.md)), released from GitHub Actions:

![AWS architecture of the timesheet app](docs/architecture.svg)

More views (inside the app, the release pipeline, the local setup) are in
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md). The diagram is editable: [docs/architecture.drawio](docs/architecture.drawio)
opens in draw.io and imports into Lucidchart.

```
browser ─HTTPS─▶ CloudFront ─▶ load balancer ─▶ ECS Fargate (1 ARM task) ─TLS─▶ RDS Postgres
```

- **A release is a git tag.** `git tag v1.2.3 && git push origin v1.2.3` runs CI on that commit, builds
  the image, applies Terraform with the new version, and fails unless the live site then reports
  that version. Rolling back is re-running an older tag's release.
- **No stored cloud keys**: GitHub signs in to AWS with short-lived tokens, through roles that trust
  only this repository.
- **One container** serves the page and the API. Rolling deploys with automatic rollback, so a bad
  release never takes the site down.
- **About $57 a month**, mostly the load balancer, public IPs, one small container and a small database.
  Deliberately left out to keep it at that: a NAT gateway, a second availability zone for the
  database, WAF.

Was a real deployment gold-plating? The goal was one command, and that's `docker compose up`. But
"something I'd actually use" includes how it ships, and deploying it surfaced real problems a laptop
never would: the load balancer rewriting forwarded headers (which broke sign-in return addresses), and
GitHub's identity-token format for the deploy roles.

## The API

The web app's backend is a JSON API under `/api`. [docs/API.md](docs/API.md) walks through it, with
sequence diagrams of the main flows. The OpenAPI document is generated from the code and served at
`/api/docs/openapi.json`, with Swagger UI at `/api/docs` (sign in first). A copy is in
[docs/openapi.json](docs/openapi.json).

## Develop

- Backend: Java 21 and Docker (for the tests). Start Postgres and Keycloak from Compose, then run the
  app with the local profiles:

  ```bash
  docker compose up -d postgres keycloak
  cd backend && ./mvnw spring-boot:run -DskipFrontend -Dspring-boot.run.profiles=local,seed
  ```

- Frontend: Node 22+. `cd frontend && npm install && npm run dev` serves on http://localhost:5173
  and forwards API calls to :8080.

## Known gaps and what I'd do next

- **Admin view of an entry's history.** The audit log has it all; there's no screen yet.
- **Protection rules on the `production` deploy environment** (only tags may deploy, a required
  reviewer). Needs admin rights on the GitHub organisation, which this account doesn't have.
- **Monitoring and alerts** beyond a budget alarm: error-rate and uptime alarms on the live site.
- **Copying last week's rows** into this week: the most common request I'd expect.
