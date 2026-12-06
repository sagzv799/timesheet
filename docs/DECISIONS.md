# Decisions

A running log of choices and why. The [README](../README.md) summarises the main ones.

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

## Signed-out requests

Health check and static files are public. Anything under `/api` or other actuator endpoints needs a
signed-in user, and an API call that isn't signed in gets a plain `401`, never a redirect to a login page
(a redirect is useless to `fetch`).

## Tests in the image build

The Docker build packages but doesn't run tests: the tests need Docker themselves (Testcontainers), and
CI already runs them before it builds the image.

## Data model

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

Caveat: the trigger doesn't stop `TRUNCATE` or a table owner dropping it. In AWS the app
connects as a database user that doesn't own the tables, so it can't do either.

## Entering time

- **15-minute increments, rounded up.** A started quarter is a billed quarter, and a 5-minute call
  doesn't vanish. Rounding is done when the duration is parsed, so stored values are always clean.
- **A bare number means hours** (`8` is 8 hours), since that's how people talk about timesheets.
  `90` is therefore rejected as more than 24 hours rather than silently read as 90 minutes. Also
  accepted: `1.5`, `1:30`, `90m`, `1h30m`.
- **One entry is at most 24 hours**, and so is one person's day in total.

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
- **Amazon Cognito in AWS, Keycloak locally** (see "Sign-in in AWS" below). Keycloak runs in Compose with ready-made test users, so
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
- **Profiles:** `local` is local sign-in (also used by tests), `seed` is the sample data, `aws` is
  Cognito. Compose runs `local,seed`.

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
  every request. Changing someone's role or deactivating them ends their sessions, so it takes effect
  on their next request.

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
  same person back in. In AWS it's Cognito's logout page, for the same reason.

## Roles and API errors

- **Two roles, checked by URL:** everything under `/api` needs `MEMBER` (everyone signed in has it);
  `/api/admin/**` and actuator endpoints other than health/info need `ADMIN`. A rule by path is easy
  to see in one place and hard to forget on a new endpoint. Finer checks (whose entry is this?) live in
  `EditPolicy`, not in annotations.
- **Errors are `application/problem+json`** (RFC 9457) with a `code` the frontend branches on:
  `signed_out` (401: go to `/login`), `csrf` (403: reload the page), `forbidden` (403). Validation and
  business-rule errors use the same shape.
- **`/api/me` answers from the session**, no database read: who you are, your role, your id.
- **Sessions outlive deploys**, so the session principal (`AppUser`) is stored serialized in Postgres.
  Changes to it must stay serialization-compatible (adding a field is fine; renaming or removing isn't),
  or every open session breaks on the next deploy.

## AWS access

- **No stored AWS keys anywhere.** GitHub Actions signs in to AWS with GitHub's own short-lived token
  (OIDC). Each role trusts only specific runs of this one repository.
- **Two roles.** `timesheet-github-plan` is read-only (plus writing Terraform's lock file); pull
  requests and `main` use it to show what would change. `timesheet-github-deploy` can change things,
  and only runs in the GitHub environment `production` can use it, so the rules for who deploys live
  in the repo's environment settings (only `v*` tags; optionally a required reviewer).
- **The deploy role is broad on purpose**: AWS's PowerUserAccess plus IAM limited to roles and
  policies named `timesheet-*`, and an explicit deny on changing the two GitHub roles themselves. An
  exact action list for everything Terraform touches (VPC, load balancer, CloudFront, ECS, RDS, ECR,
  secrets, logs) is long and breaks with provider upgrades. The trade-off: a stolen deploy token could
  do a lot in this account for up to an hour, but it can't grant itself more, and only a `production`
  run can get one.
- **The roles trust GitHub's immutable subject format** (`repo:sagzv799@<owner id>/<repo>@<repo id>:…`),
  which this repository uses. Because it includes numeric ids, a repository created later under the
  same name (after a delete or rename) can't use the roles. Found when the first CI run was refused:
  CloudTrail showed the subject GitHub actually sent.
- **Terraform state** lives in a versioned, encrypted, private S3 bucket with S3's native lock file, so
  there's no DynamoDB lock table. The bootstrap stack that creates the bucket keeps its own state
  locally; its README says how to move it into the bucket.

## Network

- **One VPC, two availability zones** (RDS requires two). Public subnets hold the load balancer and the
  app containers; private subnets hold the database, with no route to or from the internet.
- **No NAT gateway.** The containers get public IPs so they can reach ECR, Secrets Manager, CloudWatch
  and Cognito directly. A NAT gateway costs about $32 a month and adds nothing here: the containers'
  security group only lets the load balancer in, so a public IP doesn't make them reachable.
- **Each security group opens one door:** CloudFront to the load balancer (port 80, using AWS's
  managed list of CloudFront's addresses), the load balancer to the app (8080), the app to the
  database (5432). The app's only other way out is HTTPS. The database group has no outbound rules.
- **The VPC's default security group is emptied**, so anything launched without a group gets no access.
- **Not done:** VPC flow logs (cost; nothing to investigate yet), private VPC endpoints instead of
  public IPs (cost again: several endpoints at ~$7 a month each).

## Database in AWS

- **RDS Postgres 17, `db.t4g.micro`, single availability zone.** Plenty for ~40 people logging time.
  Multi-AZ would double the cost for a standby that a timesheet app can live without for the minutes
  a restore takes. Encrypted storage (20 GB, grows to 50), 7 days of automated backups, a final
  snapshot on delete, deletion protection on.
- **TLS required** (`rds.force_ssl`), and the app verifies the server's certificate against Amazon's
  CA bundle baked into the image (`sslmode=verify-full`).
- **Two database users.** Migrations run as the owner, whose password RDS generates, stores and
  rotates in Secrets Manager. The running app connects as `timesheet_app` (created in V3), which can
  read and write rows and nothing else: no schema changes, no `TRUNCATE`, and on `audit_log` only
  `SELECT` and `INSERT`. This backs up the audit trigger and closes the `TRUNCATE` gap noted above.
  A test connects as `timesheet_app` and checks each of these.
- **The app user's password never touches Terraform state or the repo.** Terraform generates it as an
  ephemeral value and writes it to Secrets Manager with a write-only attribute; Flyway sets it on the
  role at startup, as the owner. Bumping `app_db_password_version` and redeploying rotates it.
- **Locally nothing changes:** the role exists but can't log in, and the app uses the Compose user.

## Running the app in AWS

- **ECS on Fargate, one ARM (Graviton) task with 0.5 vCPU and 1 GB.** No servers to patch; Graviton is
  about 20% cheaper than x86 on Fargate. The Docker build stage runs on the build machine's own
  architecture (the jar runs anywhere), so building the ARM image doesn't emulate the slow part.
- **Rolling deploys with automatic rollback.** The new task must pass the load balancer's readiness
  check before the old one stops, so a deploy has no downtime; a release that never gets healthy is
  rolled back by ECS (deployment circuit breaker). `terraform apply` waits for the outcome, so a bad
  release fails the release pipeline.
- **Readiness, not liveness, decides traffic**: a container that's running but can't reach its
  database gets none.
- **Secrets go from Secrets Manager straight into the container's environment** at start. They aren't
  in the task definition, Terraform state or logs. The execution role can read exactly the app's two
  secrets; the app itself has no AWS permissions at all (it calls no AWS APIs).
- **Images:** release tags can't be overwritten in ECR (`v1.2.0` always means the same image), images
  are scanned on push, the last 20 releases are kept for rollback.
- **Logs** go to CloudWatch, kept 30 days. Container Insights is off (extra cost).
- **One task, no autoscaling.** 40 people logging time is a tiny load; a second task would only buy
  availability during an AWS zone failure, at double the compute cost.

## CloudFront and the app's own address

- **CloudFront is the front door**, with HTTPS on its own `*.cloudfront.net` certificate, so no domain
  or certificate has to be bought or managed. A custom domain later is an ACM certificate plus an alias.
- **Only the hashed `/assets/*` files are cached** at the edge. The page, the API, sign-in and logout
  are never cached and reach the app with all headers, cookies and query strings (except Host).
- **AWS's managed security-headers policy** adds HSTS, `X-Content-Type-Options`, `X-Frame-Options`
  and `Referrer-Policy` to every response.
- **The load balancer only answers our distribution.** Its security group allows only CloudFront's
  addresses, but every CloudFront customer shares those, so CloudFront also sends a secret header and
  the load balancer returns 403 without it. The secret is generated by Terraform and lives in its
  state; leaking it would still only let other CloudFront distributions in, not the open internet.
- **CloudFront to the load balancer is plain HTTP** inside AWS's network: there's no certificate for
  the load balancer's own `*.elb.amazonaws.com` name. A custom domain would allow HTTPS on this hop too.
- **The app is told its address instead of guessing it.** The load balancer overwrites
  `X-Forwarded-Proto` with `http`, and CloudFront doesn't pass on the host the browser used, so the app
  would think it lives at `http://<load balancer>` and build sign-in return addresses, logout
  redirects and cookies for the wrong place. In AWS, `PUBLIC_URL` (the CloudFront address) is set on
  every request by `PublicUrlFilter`, and forwarded headers are ignored entirely, so a forged
  `X-Forwarded-Host` can't steer the sign-in redirect. Redirects are relative everywhere.
- **Not done:** AWS WAF (about $5 a month plus per-request charges), CloudFront access logs.

## Sign-in in AWS: Amazon Cognito

- **Our own Cognito user pool, not Google.** There's no Google Workspace domain to restrict sign-in
  to, and a Google OAuth client means a second cloud account, a consent screen and a secret copied
  between them by hand. Cognito speaks the same OpenID Connect, so the app's sign-in code didn't
  change; everything is in one AWS account and Terraform wires the return and logout addresses up
  from the CloudFront address. Free under 10,000 monthly users.
- **The pool is the invite list.** Self-sign-up is off; only an admin can add someone, and Cognito
  emails them a temporary password. So the app accepts anyone the pool vouches for with a verified
  email (`closed-directory` in `SignInPolicy`), still checking the issuer exactly. The company-domain
  rule, with Google Workspace's `hd` check, stays for a deployment that has Workspace.
- **Optional second factor** (authenticator app), 12-character passwords, account recovery by email,
  and "user not found" looks the same as "wrong password" on the sign-in page.
- **Logout ends the Cognito session too.** Providers want different logout parameters, so the logout
  address is a template in configuration (`{home}`, `{idToken}`); Keycloak and Cognito each have one.
- **The client secret is in Terraform state.** Cognito generates it, so Terraform has to read it to
  hand it to ECS through Secrets Manager. The state lives in the encrypted, private state bucket. The
  Secrets Manager copy is write-only, so the read-only plan role never needs to read secrets.
- **The sign-in page is branded** with Cognito's managed login: the app's teal, its logo and a light
  page, set in Terraform (`infra/branding/settings.json` plus the logo). Managed login needs the
  Essentials plan, which is free up to 10,000 monthly users. Locally, Keycloak gets a small theme
  (`keycloak/themes/timesheet`) on top of its own, so a reviewer sees the same look.
- **Admins** are still a Parameter Store list of emails, so nobody's email is in the repository.
- **A test boots the whole app with the `aws` profile** (`AwsProfileStartupTest`), so a broken
  `application-aws.yml` fails the build instead of producing a container that won't start in ECS.

## Releases

- **A release is a version tag** (`git tag v1.2.3 && git push origin v1.2.3`). The release workflow
  runs all of CI against the tagged commit, builds the ARM image, pushes it to ECR as that version,
  and runs `terraform apply` with it. The image tag is the only thing that changes between releases,
  and it's an ordinary Terraform variable, so infrastructure and app deploy the same way.
- **The pipeline checks the right version is live.** ECS can roll a bad release back and still report
  the service "steady", so after the apply a smoke test asks `/actuator/info` through CloudFront and
  only passes if it reports the new version and health is `UP`.
- **Re-running a release works.** Tags are immutable in ECR, so if the image is already there it's
  reused instead of failing the push.
- **One release at a time**; a second tag waits rather than racing the first.
- **Pull requests show their Terraform plan** in the run summary, using the read-only role, planned
  against the live release so only the PR's own infrastructure changes appear.
- **Rolling back** is re-running an older tag's release workflow from the Actions tab: its image is
  still in ECR, so it's reused and deployed as before. No new tag needed.
- **Known gap: no protection rules on the `production` environment.** Setting them (only `v*` tags may
  deploy; a required reviewer) needs admin rights on the repository, which this account doesn't have
  in the organisation that hosted it. Until someone with admin adds them, anyone with write access could
  push a workflow that deploys. The deploy role still can't do anything outside this project's
  resources and roles.

## API errors

- **One shape for every error**: an RFC 9457 problem document (`application/problem+json`) with a
  stable `code` for the frontend and a `detail` written for a person. Validation adds
  `errors: [{field, message}]`. The security layer's 401/403 already used it; now everything does.
- **Business rules have their own codes** (`week_submitted`, `period_locked`, ...) on a 409, because the
  request was fine and the state of the data is what says no. A stale edit is `stale` (409).
- **Someone else's entry is a 404, not a 403.** Members can't see each other's time, so the API doesn't
  confirm that an entry they can't see exists.
- **Nothing internal reaches the browser.** Database errors become a generic `conflict` and unexpected
  exceptions a generic `internal` (500); the real cause, with SQL or stack trace, goes to the log.

## Projects and tasks

- **Everyone reads, admins change.** `GET /api/projects` is the entry picker: active projects with
  their active tasks, in two queries however many projects there are. Changes live under
  `/api/admin`, so the route rule alone keeps members out.
- **A project's code is fixed once created.** It's what people type in quick entry and what appears in
  exports; renaming it would make old exports and muscle memory wrong. Name, client and billable can
  change. Codes are upper-cased for you and checked against the same rule as the database.
- **Task names are unique per project ignoring case**, so "Development" and "development" can't both
  exist.
- **Archive, never delete**, for both. A no-op (archiving something already archived) writes no audit
  row, so the history only shows real changes.

## Logging time

- **Durations travel as text** (`"1.5"`, `"1:30"`, `"90m"`) and are read on the server, so rounding has
  exactly one implementation (`Durations`, with its own tests). Responses carry `minutes` to compute with
  and `hours` to display.
- **Every edit and delete names the version it was based on.** A stale copy gets 409 `stale` instead of
  overwriting someone else's change, whether that change was a second or an hour ago. (JPA's own
  version check only catches the overlapping-transaction case; this catches the human one.)
- **One person's changes happen one at a time.** Each write locks the owner's user row first
  (`SELECT ... FOR UPDATE`), so two entries saved at once can't together push a day past 24 hours, and
  (step 4.4) an edit can't slip into a week while it's being submitted. Different people never wait
  for each other.
- **Archived projects and tasks:** no new time on them, and no moving an entry onto one; but an entry
  already there can still be corrected, so archiving doesn't freeze last week's typos.
- **A day holds at most 24 hours** across all of a person's entries.
- **Admins can change or delete anyone's entries, but not create time for someone else.** Fixing a
  mistake is the need; logging on someone's behalf invites "who actually worked this?" questions. They
  follow the same lock and submitted-week rules as everyone else, and are the audited actor.

## The week view

- **One call per screen.** `GET /api/weeks/{monday}` returns the week's status, the lock date, seven
  days with totals, a grid row per project and task, totals per project, and the entries with names
  attached: six small queries however many entries there are.
- **The server says which days the viewer can change** (`days[].editable`, from the same `EditPolicy`
  the writes use), so the screen greys out closed days without re-implementing the rules, and can never
  disagree with what a save would do.
- **Weeks are addressed by their Monday**; any other date is a 400 that names the right Monday.
- **Admins read anyone's week** with `?userId=`; for a member, someone else's week is "not found".

## Submitting and reopening

- **Submitting is the owner's own act.** Nobody, admins included, submits a week for someone else:
  a submitted week means "this is my time".
- **An empty week can be submitted.** A holiday week is a real answer, and refusing it would leave
  people unable to close it.
- **Reopening is admin-only and needs a reason**, recorded in the audit log next to who did it. The
  `timesheets` row keeps who reopened it and when; the reason lives only in the audit log.
- **Pointless reopens are refused:** a week that isn't submitted, or one entirely inside the closed
  period (it would unlock nothing). A partly closed week can be reopened; only its open days become
  editable.
- **Submit and reopen take the same per-person lock as entry writes**, so an edit can't land halfway
  through either.

## Concurrency, tested

`ConcurrencyTest` fires two requests for the same person at the same instant on two threads, with real
commits, 20 times per scenario: two entries that together would pass 24 hours (exactly one lands), two
edits of the same version (one wins, one is `stale`), and a save racing a submit (time never lands in
a week after it was submitted). With the per-person lock taken out, 39 of the 60 runs fail: the day
reached 28 hours, and entries landed in submitted weeks. The same-version case still passes without
it, because the entry's version column catches that one on its own.

## The frontend

- **TanStack Query for all server data.** Screens never call `fetch` themselves; hooks do, and every
  change says which cached weeks it makes stale, so the screen redraws from the server's answer instead
  of patching its own copy. A failed edit refetches too (a `stale` error means our copy is old). An
  expired session sends you to sign in; client errors aren't retried.
- **Dates are `YYYY-MM-DD` strings, never time-zone-bound `Date`s.** `new Date("2026-12-07")` is
  midnight UTC, which is Sunday evening in New York: one wrong zone and the week shifts by a day.
  Arithmetic is done in whole days; "today" is the local date. The tests reuse the backend's
  `WeekMath` cases so both sides agree.
- **The week is in the address** (`/weeks/2026-12-07`): bookmarkable, and Back works. A non-Monday is
  corrected to its Monday by replacing the history entry, so Back doesn't bounce through it.
- **The grid is a real table**, so screen readers announce row and column headers and it pastes into
  a spreadsheet. Empty cells are blank, so the time that was logged stands out. Days you can't change
  are shaded, with the reason on hover, taken from the server's `editable` flag.
- **Editing happens in a side panel opened from the grid.** Cells on days you can change are buttons
  (so keyboard and screen-reader users reach them); closed days are plain text. The panel lists the
  cell's entries (a cell can hold several) with edit and delete, and a form already filled in with
  that project, task and day. Delete asks once more inline rather than with a browser pop-up.
- **The form offers only what the server would accept:** active projects and tasks, and only days you
  can change. An entry on a project archived since keeps it in the list, marked "(archived)", so it
  can still be corrected. Durations go to the server as typed; its refusals appear in the panel in
  its own words, and a `stale` refusal shows the newer copy, already refetched.
- **Quick add: one line, one entry** (`[day] code/task duration [note]`, e.g. `tue acme/dev 2 code
  review`), because people who log time every day hate clicking. Project and task match on prefixes,
  an exact match beats a longer one, and anything ambiguous is reported, never guessed. Without a day
  it's today, if today is an open day of the week on screen; otherwise it asks. A live preview says
  exactly what Enter will log. The parser and suggestions are plain functions with their own tests;
  the duration still goes to the server as typed.
- **The box stays focused after Enter**, so the next line can be typed straight away. It's read-only,
  not disabled, while saving: browsers take focus away from a disabled field (jsdom doesn't, which is
  why only the browser check caught it; a test now holds a save open and checks).
- **Keyboard shortcuts across the week**: `/` or `n` quick add, `[` `]` weeks, `t` this week, `?` the
  list. They're ignored while typing in a field, while a panel is open, and with Ctrl/⌘/Alt held, so
  typing in a note or using the browser's own shortcuts never triggers one.
- **The grid is one tab stop ("roving focus")**: arrows move between rows and open days (closed days
  are skipped), Home/End jump along the row, Enter opens the cell. Tab gets past the grid in one press
  instead of fifty. Closing the panel puts focus back on whatever opened it, so you keep your place.
- **Submitting asks first, and says what you're handing in**: the total, and any Monday-to-Friday day
  you can still change that has nothing logged (the usual mistake), or "nothing is logged" for an
  empty week. It's an inline confirmation with focus on Submit, not a browser pop-up. After it, the
  server's answer replaces the week, so every way to add time disappears on its own. A refusal (say,
  submitted in another tab) reloads the week and keeps the server's message on screen.

## Admin

- **The overview is people by weeks for a period** (a month by default, any range up to 27 weeks),
  with hours, status and totals per week and per person. Only days inside the period count: December
  includes the week of 30 November, but only its December days. Each cell opens that person's week,
  read-only, where a submitted week can be reopened with a reason. The period is in the address, so
  Back works and a view can be bookmarked or shared.
- **"Missing" means a week that's over and still not submitted**, so the admin knows who to chase.
  Not for people who have been deactivated, and not for weeks before someone's first sign-in (unless
  they logged time in them anyway). Deactivated people still appear if they logged time in the period,
  because their hours still have to be billed.
- **The CSV export is one row per week, person and project**, with hours to two decimals, billable
  yes/no and the week's status. That shape pivots in any spreadsheet. It's RFC 4180 (quoted where
  needed, CRLF line ends), starts with a byte-order mark so Excel reads names as UTF-8, and is sent
  `no-store`. Text starting with `=`, `+`, `-`, `@`, tab or carriage return gets a leading `'`, so
  a project called `=HYPERLINK(...)` arrives as text instead of running as a formula. Numbers are
  written as they are.
- **Close books ("locked through" a date)**: nothing on or before it can be added, changed or deleted,
  by anyone, admins included. Submitting a week in a closed period is still allowed: it changes no
  hours, and finance would rather have it submitted late than never. Reopening a week that's entirely
  closed is refused, since nothing in it could change. Only up to today: you close a period that's over. It can be
  moved back or cleared, because mistakes happen, but only after a confirmation, and every change is
  in the audit trail with who, when and the optional reason.
- **People are created at first sign-in and never deleted**: their time stays billable. Admins change
  roles and deactivate or reactivate people. A session remembers the role it signed in with, so any
  of these changes also **ends that person's sessions** (Spring Session finds them by sign-in
  identity). The change takes effect on their next request, not their next sign-in.
- **Admins can't change their own account**, so the last admin can't lock everyone out by accident.
  The screen doesn't offer it, and the server refuses it with `cannot_change_yourself`.
- **The admin screens are only shown to admins** (members going to `/admin` land on their own week),
  but that's a convenience. The protection is the server: everything under `/api/admin` needs the
  admin role.

## The timer

- **On the server, one per person.** A running timer is a row keyed by the person, so it survives
  reloads, a second tab, another device and deploys. Starting a second one is refused.
- **Stopping logs a normal entry through the same service as typing one**, so every rule applies:
  closed books, a submitted week, 24 hours in a day, an archived project. If logging is refused, the
  timer keeps running and nothing is lost; it can be corrected or discarded.
- **Rounded up to 15 minutes, never to nothing**: a 3-minute call is 0:15. The Stop button shows what
  it will log before you press it.
- **Booked on the day it started, where the person is.** The server stores the instant; the browser
  sends the local date it started on (checked to be within a day of the server's). A timer running
  past midnight lands on the day the work began.
- **A forgotten timer isn't logged as 60 hours.** Past 24 hours, stopping is refused with
  `timer_too_long` and the screen asks how much to log instead.
- **The clock shown allows for a wrong device clock**: the server says what time it is, and elapsed
  time is counted from that, not from the device's clock.
- **`s` starts or stops it** (the plan said `t`, but `t` was already "this week" and people would
  have learned it). Like the other shortcuts it's ignored while typing or while a panel is open.
  The start form remembers the last project and task timed, so starting is usually `s`, Enter.

## Polish

- **Every page has its own title** ("7 – 13 Dec 2026 · Timesheet", "People · Admin · Timesheet"):
  screen readers announce it on navigation, and tabs and history entries can be told apart.
- **"Skip to content"** is the first Tab stop, and keyboard focus has one visible style everywhere.
- **Errors in words people can use.** A request that never reached the server says so ("Can't reach
  the server. Check your connection…") instead of the browser's "Failed to fetch"; a proxy's error
  page during a deploy becomes "The server had a problem. Try again in a moment." Those two kinds are
  retried automatically; a refusal from our own rules (4xx) isn't.
- **Empty states that say what to do**: no projects yet tells members an admin adds them (instead of
  empty pickers), and the projects screen says to create the first one.

## API documentation

- **The OpenAPI document is generated from the controllers** (springdoc), so it can't drift from the
  code. A small config adds what the code can't say: sign-in and CSRF, and the shared error shape.
  Each operation lists its own business-rule codes.
- **Served under `/api/docs`** (`openapi.json` and Swagger UI), so it needs a signed-in member like
  the rest of the API: an internal tool's map of endpoints isn't for the open internet. "Try it out"
  uses your session and sends the CSRF header for you.
- **A copy lives in `docs/openapi.json`** so the spec can be read on GitHub without running anything.
  A test regenerates it and fails if the committed copy differs, with the command to refresh it.
- **`docs/API.md`** is the readable version: conventions, endpoints, error codes, and sequence diagrams
  of sign-in, logging time, a stale edit, submit and reopen, the timer, closing the books, and
  changing someone's access.

