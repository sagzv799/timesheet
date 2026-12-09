# Timesheet

A timesheet app for a consultancy of about 40 people who bill by the hour. You log time against a
project and task, see your week add up, and submit it on Friday. Admins see everyone's weeks, chase the
ones that are missing, export the hours for billing, and close the books once a month is invoiced.

I tried to build the kind of tool I'd be happy to keep open in a tab all day. Logging time should take
seconds, mostly from the keyboard, and it should be hard to get the numbers wrong.

- Run it locally: `docker compose up --build`, then open http://localhost:8080

More detail lives in `docs/`: a [user guide](docs/USER-GUIDE.md) with screenshots,
[the decisions log](docs/DECISIONS.md), [the architecture](docs/ARCHITECTURE.md),
[the API](docs/API.md), and [how it was built](docs/HOW-IT-WAS-BUILT.md).

---

## Running it

All you need is Docker:

```bash
docker compose up --build
```

Then open http://localhost:8080. Locally, sign-in goes through Keycloak (standing in for the real
sign-in page) with four test accounts:

| Username / password | Who | Good for trying |
|---|---|---|
| `alice` / `alice` | Alice Martin, member | Two weeks of sample time to log, edit and submit |
| `bob` / `bob` | Bob Okafor, member | Hasn't submitted last week, so he shows up as missing |
| `dana` / `dana` | Dana Reyes, admin | The admin side: overview, CSV export, people, projects, closing the books |
| `eve` / `eve` | Not part of the company | Gets turned away at sign-in, with an explanation |

`docker compose down -v` resets everything to the sample data.

To work on the code with the backend and frontend running on their own, see
[Working on it](#working-on-it).

### A quick tour

![Logging two entries from the keyboard with quick add](docs/guide/quick-add.gif)

The [user guide](docs/USER-GUIDE.md) walks through every screen. If you'd rather just poke at it:

1. Sign in as Alice and type `acme/dev 1.5 fixed login bug` into the box at the top, then Enter. Try
   `tue acme/des 2 wireframes` too. You only need the first few letters of a project or task.
2. Press `?` to see the shortcuts. Arrow keys move around the grid, Enter opens a cell, and `[` / `]`
   change week.
3. Press `s` to start the timer and `s` again to stop it. The time shows up in the grid.
4. Hit **Submit week…**. It points out any weekday you left empty, and after that the week is locked.
5. Sign in as Dana and open **Admin**. Last month shows who hasn't submitted. Click a cell to open that
   week, try **Export CSV**, then close the books through the end of last month.

---

## What's in it

**For people logging time:** a weekly grid (a row per project and task, a column per day, with totals),
three ways to log time (a one-line quick add, clicking a cell, or a timer), editing and deleting
entries, and a submit step at the end of the week. You can do all of it from the keyboard.

**For admins:** an overview of everyone's weeks for any period, which also flags missing timesheets.
There's a CSV export for billing, and admins can reopen a submitted week (with a reason), close the
books through a date, and manage people and projects.

**Underneath:** every change is recorded in an append-only audit log. Sign-in uses OpenID Connect
(Amazon Cognito on AWS). The whole thing is deployed to AWS and released by pushing a git tag.

---

## Key design decisions

The full log, with more reasoning than fits here, is in [docs/DECISIONS.md](docs/DECISIONS.md).

### Time is stored in minutes, in 15-minute steps, rounded up

A started quarter-hour is a billed quarter-hour, and a five-minute call shouldn't round down to nothing.
People can type `1.5`, `1:30`, `90m` or `2h`. A plain number means hours, because that's how people talk
about timesheets, so `90` gets refused as more than a day instead of quietly becoming 90 minutes.
Minutes are stored as whole numbers, never floats, so totals and the export are always exact. A day
can't add up to more than 24 hours.

### Submitting and closing the books actually mean something

You can edit and delete your own time, but not in a week you've submitted, and not on or before the
date the books were closed. Without those limits, "submit" and "close the books" would just be labels.

Admins can fix anyone's entries, but only where the owner still could. The books-closed date applies to
admins too, because books that an admin can quietly change aren't closed. An admin can move the date
back if they really need to, and that change is recorded with a reason.

One less obvious rule: moving an entry to another day needs both days to be editable. Otherwise
you could move time out of a submitted week, which is a back door for deleting from it.

All of these rules live in one plain Java class, `EditPolicy`, and its tests try every combination.

### Deleting really deletes, and the audit log keeps the history

Every change (to an entry, a week, a project, a person or the lock date) writes a row to the audit log
with who, when, and the record before and after. It's written in the same database transaction as the
change, so you can't get one without the other. The database won't let anyone update or delete audit
rows, and in AWS the app's own database user can only add to that table.

Because the history lives there, deleting an entry removes the row for real. I chose that over a
"deleted" flag, because a flag has to be remembered in every query, total and export, and forgetting it
once is a billing error.

There's no screen for browsing the audit log yet. That's the first thing on my list below.

### Members can't see each other's time

Only admins can. If you ask for someone else's entry, the API answers "not found" rather than
"forbidden", so it doesn't even confirm the entry exists.

### Two people editing at once

Every edit says which version of the entry it was based on, and if someone changed it in the meantime,
the edit is refused instead of overwriting their change. Each person's changes are also handled one at
a time, so submitting a week can't race with adding an hour to it. There's a test that runs the two
together, and it fails if you take the lock out.

### Sign-in

The backend handles all of the OpenID Connect sign-in, and the browser only ever gets a session cookie
it can't read. There are no tokens in the browser for a script to steal, nothing to refresh, and no
cross-origin setup, since the page and the API come from the same place. Sessions are kept in
Postgres, so a deploy doesn't sign anyone out. Logging out ends the sign-in provider's session too.

The app stores no passwords. On AWS, sign-in is an Amazon Cognito user pool that only an admin can add
people to, with optional two-factor. Locally it's Keycloak. Accounts are matched on the provider's
identity rather than on email, so the same address at a different provider can't take an account over.
Changing someone's role, or deactivating them, signs them out straight away.

The cost is relying on an identity provider instead of a simple login form. For an internal tool I think
that's the right trade: no password storage, resets or brute-force protection to build, and two-factor
comes for free. If the company used Google Workspace, switching to it is a configuration change.

### Things I deliberately left out

- **Start and end times.** People bill durations, and storing times means dealing with overlaps,
  time zones and midnight for no benefit. The timer just produces a duration.
- **Rates and invoicing.** That's a different product. Projects have a "billable" flag, which is all
  the export needs.
- **An approval step.** Submitting is the commitment, and an admin can reopen a week if something's
  wrong. Approving every week would just be another Friday chore for someone.
- **Per-project permissions.** With 40 people, anyone can log time to any active project.
- **Notifications.** The overview shows who's missing. Reminders can come later if people want them.
- **A mobile layout,** configurable week starts, and multiple time zones.

---

## How it's put together

```
users ─┬─< time_entries >── tasks >── projects
       ├─< timesheets          (one per person per week: OPEN or SUBMITTED)
       └── timers              (at most one per person)
period_lock                    (a single row: books closed through a date)
audit_log                      (append-only: who, what, before, after)
```

A time entry is just a person, a project, a task, a date, the minutes and a note. It has no status of
its own: whether it can change depends on its week and the books-closed date, so that's stored in one
place only. Dates are plain calendar dates, so Tuesday's hours stay on Tuesday wherever you are.
Nothing an entry points to is ever deleted. People get deactivated and projects get archived, so old
time always has someone and something to bill. The database also enforces what it can by itself, like
15-minute multiples and a task belonging to its project.

The backend is a Spring Boot app split by feature: entries, weeks, the timer, projects, the lock date,
people, and the admin overview. The rules that matter most (`EditPolicy`, durations and week maths) are
plain Java in their own package, so they're quick to test. Every change to someone's time goes through the same
steps: lock that person, check the rules, save, write the audit row. The timer logs time through the same
service as a typed entry, so it can't skip a rule.

The frontend is React and TypeScript, and it only talks to the API through typed hooks. After every
change it redraws from the server's answer rather than guessing.

There are diagrams of all this, including the AWS setup, in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Tests

There are about 390 backend tests and 150 frontend tests, focused on the things that would hurt:

- **The rules:** week edges (year ends, week 53), every duration format, and every path through `EditPolicy`.
- **The API against a real Postgres:** submitting and reopening, closed books, the 24-hour limit, stale
  edits, archived projects, members poking at other people's data, and the exact CSV output.
- **The concurrency test** described above.
- **Security:** CSRF, cookie flags over real HTTP, the sign-in rules, and the database user's permissions.
- **The screens:** keyboard paths, focus, and what can and can't be edited.
- **End to end:** 29 scenarios in Gherkin, run by Playwright in a real browser against the running app:
  signing in through Keycloak, logging time three ways, the timer, submitting and reopening, and the
  admin screens. Each scenario makes its own people and projects, so they run in parallel and can
  be rerun safely. See [e2e/README.md](e2e/README.md) for how to run them, what they cover, and the
  steps for writing more.

I also used every screen in a real browser before calling it done. That caught a handful of bugs the
tests had missed, and the behavioural ones now have tests of their own.

```bash
cd backend && ./mvnw verify        # backend, plus the frontend built into the jar (needs Docker)
cd frontend && npm test            # frontend only
cd e2e && npm test                 # end to end, against `docker compose up`
```

## How I built it

I built it in small stages and finished each one, with tests and a merged pull request, before moving
on. The things that are hardest to change later came first: the data model, the editing rules and
sign-in. Next I deployed it to AWS while it was still small, so every feature after that shipped the
same way. Then came the API, the screens, the admin side, and last of all the timer and polish. That
way, if I'd run out of time, the core would still have been finished.

Some things changed along the way. Google sign-in became Cognito, the timer moved to `s` because `t`
was already taken, and using the admin screens myself changed how missing timesheets are counted. The
full story is in [docs/HOW-IT-WAS-BUILT.md](docs/HOW-IT-WAS-BUILT.md).

## Deployment

It runs on AWS, defined in Terraform ([infra/](infra/README.md)) and released from GitHub Actions.

![AWS architecture of the timesheet app](docs/architecture.svg)

To release, push a version tag (`git tag v1.2.3 && git push origin v1.2.3`). The pipeline tests that
commit, builds the image, applies Terraform with the new version, and only passes once the live site
reports that version. Rolling back means re-running an older tag's release. GitHub signs in to AWS with
short-lived tokens, so no AWS keys are stored anywhere. One container serves both the page and the API,
and deploys roll over with no downtime and roll back on their own if the new version doesn't come up
healthy.

It costs about $57 a month, mostly the load balancer, public IPs, one small container and a small
database. I left out a NAT gateway, a standby database and a firewall to keep it there.

Deploying it for real wasn't strictly needed, since `docker compose up` is enough to try it. But how an
app ships is part of whether you'd actually use it, and deploying caught two problems a laptop never
would have: the load balancer rewriting headers (which broke the sign-in redirect), and GitHub's token
format for the deploy roles. The diagram's source, [docs/architecture.drawio](docs/architecture.drawio),
opens in draw.io and imports into Lucidchart.

## The API

Everything the web app does goes through a JSON API under `/api`. [docs/API.md](docs/API.md) explains
it, with sequence diagrams of the main flows. The app also serves its own OpenAPI document at
`/api/docs/openapi.json`, with Swagger UI at `/api/docs` (you need to sign in first), and there's a copy
in [docs/openapi.json](docs/openapi.json).

## Working on it

For day-to-day work I don't run the app in Docker. Only the database and Keycloak run in containers,
while the backend and frontend run on their own, so changes show up without rebuilding an image.

You'll need Java 21, Node 22 or later, and Docker.

**1. Start Postgres and Keycloak**

```bash
docker compose up -d postgres keycloak
```

That starts only those two services, not the `app` one, so port 8080 stays free for the backend. If
you ran the whole thing with `docker compose up` earlier, its `app` container is still holding 8080:
`docker compose stop app` frees it, and your data stays.

Postgres listens on localhost:5433 and Keycloak on http://localhost:8081. Keycloak is slow to start
the first time, and `docker compose ps` shows it as `healthy` once it's ready.

**2. Run the backend** (in its own terminal)

```bash
cd backend
./mvnw spring-boot:run -DskipFrontend -Dspring-boot.run.profiles=local,seed
```

This serves the API on http://localhost:8080. The `local` profile signs in through the Keycloak
container, and `seed` loads the sample people, projects and time. Flyway runs the migrations on
startup. `-DskipFrontend` skips the npm build, because Vite serves the screens in development.

**3. Run the frontend** (in another terminal)

```bash
cd frontend
npm install
npm run dev
```

**4. Open http://localhost:5173** and sign in with one of the test accounts above.

Use 5173, not 8080. Vite passes `/api`, `/login`, `/oauth2`, `/logout` and `/actuator` through to the
backend, so the browser sees one address, just like in production, and the session cookie and CSRF
work the same way.

**Making changes**

- Frontend changes show up in the browser as soon as you save.
- The backend restarts itself, in about a second, whenever its compiled classes change (Spring Boot
  devtools). Saving a `.java` file isn't enough on its own: something has to compile it. In IntelliJ,
  press ⌘F9 (Build Project), or turn on *Build project automatically* to do it on save. From a
  terminal, run `./mvnw compile -DskipFrontend` in `backend`. You stay signed in across restarts,
  because sessions are kept in the database.
- A new database migration goes in `backend/src/main/resources/db/migration` and runs on the next
  restart.
- Devtools is only used when running from source: it's left out of the jar, so the Docker image and
  AWS never have it.

**Stopping and resetting**

```bash
docker compose stop                # stop Postgres and Keycloak, keep the data
docker compose down -v             # remove them and the database, back to the sample data
```

## What I'd do next

- A screen for admins to see an entry's history. The audit log already has all of it.
- Error-rate and uptime alerts on the live site. Right now there's only a budget alert.
- A "copy last week" button. I'd expect it to be the first thing people ask for.
- Protection rules on the production deploy (only tags can deploy, plus a required reviewer). That
  needs admin rights on the GitHub organisation, which this account doesn't have.
