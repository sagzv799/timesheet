# The API

The backend's HTTP API: how it works, every endpoint, and sequence diagrams of the flows that matter.
How the pieces fit together (AWS, the app's layers, releases) is in [ARCHITECTURE.md](ARCHITECTURE.md).

- **Machine-readable spec:** OpenAPI 3.1, generated from the code. A running app serves it at
  [`/api/docs/openapi.json`](http://localhost:8080/api/docs/openapi.json), with Swagger UI at
  [`/api/docs`](http://localhost:8080/api/docs) (sign in first). A copy is kept in
  [`docs/openapi.json`](openapi.json); a test fails if it falls behind the code.
- **The web app is the only client**, on the same origin. There are no API keys or bearer tokens.

## Conventions

| | |
|---|---|
| **Authentication** | A session cookie (`TIMESHEET_SESSION`, HttpOnly), set by signing in through the browser at `/login`. See [Signing in](#signing-in). |
| **CSRF** | Every POST, PUT and DELETE echoes the `XSRF-TOKEN` cookie in an `X-XSRF-TOKEN` header. |
| **Roles** | Everything under `/api` needs a signed-in member; `/api/admin/**` needs an admin. Finer rules (whose entry is this?) are in `EditPolicy`. |
| **Time** | Whole `minutes`, multiples of 15. `hours` is the same value with two decimals, for display. Durations are sent as text (`1.5`, `1:30`, `90m`, `2h`) and the server reads and rounds them. |
| **Dates** | `YYYY-MM-DD`, no time zone. Weeks run Monday to Sunday and are named by their Monday. |
| **Concurrency** | Entries carry a `version`. Changes send the version they were based on; a stale one gets 409 `stale`. One person's writes are serialised. |
| **Errors** | RFC 9457 `application/problem+json`: `status`, a stable `code`, a `detail` for people, the `instance` path; `errors` lists fields on `validation`. |

```json
{ "status": 409, "code": "week_submitted",
  "detail": "This week has been submitted. Ask an admin to reopen it.", "instance": "/api/entries" }
```

## Endpoints

### Everyone signed in

| Method | Path | What | Success |
|---|---|---|---|
| GET | `/api/me` | Who is signed in | 200 |
| GET | `/api/projects` | Active projects and their active tasks | 200 |
| GET | `/api/weeks/{monday}` | A week: days, rows, totals, entries, status. Admins: `?userId=` | 200 |
| POST | `/api/weeks/{monday}/submit` | Submit your week | 200 (the week) |
| POST | `/api/entries` | Log time `{projectId, taskId, date, duration, note}` | 201 |
| PUT | `/api/entries/{id}` | Change an entry (same fields + `version`) | 200 |
| DELETE | `/api/entries/{id}?version=` | Delete an entry | 204 |
| GET | `/api/timer` | Your running timer | 200, or 204 if none |
| POST | `/api/timer` | Start a timer `{projectId, taskId, note}` | 201 |
| POST | `/api/timer/stop` | Stop it and log the time `{date?, duration?}` | 201 (the entry) |
| DELETE | `/api/timer` | Discard it | 204 |

### Admins

| Method | Path | What | Success |
|---|---|---|---|
| GET | `/api/admin/overview?from=&to=` | People × weeks for a period, with totals and overdue weeks | 200 |
| GET | `/api/admin/export.csv?from=&to=` | The period as CSV, one row per week, person and project | 200 `text/csv` |
| POST | `/api/admin/weeks/{monday}/reopen?userId=` | Reopen a submitted week `{reason}` | 200 (the week) |
| GET / PUT / DELETE | `/api/admin/lock` | The books-closed date `{lockedThrough, reason?}` | 200 / 200 / 204 |
| GET | `/api/admin/people` | Everyone who has signed in | 200 |
| PUT | `/api/admin/people/{id}/role` | Change a role `{role}` (ends their sessions) | 200 |
| POST | `/api/admin/people/{id}/deactivate`, `/activate` | Deactivate (ends their sessions) or reactivate | 200 |
| GET / POST | `/api/admin/projects` | Every project and task / create one `{code, name, client, billable}` | 200 / 201 |
| PUT | `/api/admin/projects/{id}` | Change name, client, billable | 200 |
| POST | `/api/admin/projects/{id}/archive`, `/unarchive` | Archive or unarchive | 200 |
| POST | `/api/admin/projects/{id}/tasks` | Add a task `{name}` | 201 |
| PUT | `/api/admin/tasks/{id}` | Rename a task | 200 |
| POST | `/api/admin/tasks/{id}/archive`, `/unarchive` | Archive or unarchive | 200 |

### Outside `/api`

| Path | What |
|---|---|
| `GET /login` | Starts sign-in with the identity provider |
| `POST /logout` | Ends the session; answers `{redirectUrl}` (the provider's logout page) |
| `GET /actuator/health`, `/actuator/info` | Health and the running version (public) |

### Error codes

| Status | Codes |
|---|---|
| 400 | `validation`, `malformed_request`, `invalid_duration`, `invalid_task`, `not_a_monday`, `bad_period`, `period_too_long`, `lock_in_future`, `bad_day` |
| 401 | `signed_out` |
| 403 | `forbidden` (not an admin), `csrf` (token missing or stale) |
| 404 | `not_found` (also for someone else's entry or week, so its existence isn't confirmed) |
| 409 | `stale`, `week_submitted`, `period_locked`, `day_over_24h`, `archived`, `already_submitted`, `not_submitted`, `not_locked`, `duplicate_code`, `duplicate_task`, `cannot_change_yourself`, `timer_running`, `no_timer`, `timer_too_long` |
| 500 | `internal` (details go to the log, never the response) |

---

## Sequence diagrams

Locally the browser talks to the app directly; in AWS, requests go through CloudFront and a load
balancer first. Those hops are left out below.

### Signing in

OpenID Connect, with the backend doing all of it. The browser never holds a token.

```mermaid
sequenceDiagram
    autonumber
    actor U as Browser
    participant A as App (Spring Security)
    participant IdP as Identity provider<br/>(Cognito / Keycloak)
    participant DB as Postgres

    U->>A: GET /api/me
    A-->>U: 401 signed_out
    U->>A: GET /login
    A-->>U: 302 to the provider<br/>(state, nonce, PKCE challenge)
    U->>IdP: Sign in
    IdP-->>U: 302 /login/oauth2/code/…?code=…&state=…
    U->>A: GET /login/oauth2/code/…
    A->>IdP: Exchange code + PKCE verifier (+ client secret)
    IdP-->>A: ID token
    A->>A: Verify token. SignInPolicy:<br/>trusted issuer, verified email, allowed account
    alt refused (e.g. not part of the company)
        A-->>U: 302 /?signin_error=domain_not_allowed
    else allowed
        A->>DB: Find user by issuer + subject,<br/>or create on first sign-in (audited)
        A->>DB: Store session (Spring Session)
        A-->>U: 302 / with Set-Cookie TIMESHEET_SESSION (HttpOnly)<br/>and XSRF-TOKEN (readable by the page)
        U->>A: GET /api/me (cookie)
        A-->>U: 200 {id, name, email, role, admin}<br/>from the session, no database read
    end
```

### Logging time

Every write follows this shape: session and CSRF checks, the person's row locked, the rules, the
change and its audit row in one transaction.

```mermaid
sequenceDiagram
    autonumber
    actor U as Browser
    participant F as Security filters
    participant C as EntryController
    participant S as TimeEntryService
    participant P as EditPolicy
    participant DB as Postgres

    U->>F: POST /api/entries<br/>Cookie: session · X-XSRF-TOKEN<br/>{projectId, taskId, date, duration: "1.5", note}
    F->>F: Session → signed-in member?<br/>X-XSRF-TOKEN matches the cookie?
    F->>C: (401 signed_out / 403 csrf otherwise)
    C->>C: Validate body (400 validation)
    C->>S: create(actor, input)
    S->>DB: BEGIN · SELECT … FROM users WHERE id = ? FOR UPDATE
    Note over S,DB: One person's writes happen one at a time:<br/>a submit can't slip in between check and insert
    S->>S: Durations.parse("1.5") → 90 minutes<br/>(rounded up to 15 · 400 invalid_duration)
    S->>DB: Project and task exist, task belongs to project, neither archived?
    S->>P: May this person change this day?
    P-->>S: Allowed, or Denied: period_locked / week_submitted
    S->>DB: Minutes already logged that day (+90 ≤ 24 h? else 409 day_over_24h)
    S->>DB: INSERT time_entries
    S->>DB: INSERT audit_log (who, CREATE, after-snapshot)
    S->>DB: COMMIT
    C-->>U: 201 Location: /api/entries/42 {id, minutes: 90, hours: 1.50, version: 0, …}
    U->>C: GET /api/weeks/2026-12-07 (cached week marked stale, refetched)
```

### Changing an entry someone else changed first

```mermaid
sequenceDiagram
    autonumber
    actor T1 as Tab 1
    actor T2 as Tab 2
    participant A as App
    participant DB as Postgres

    T1->>A: GET /api/weeks/… → entry 42, version 3
    T2->>A: GET /api/weeks/… → entry 42, version 3
    T1->>A: PUT /api/entries/42 {…, version: 3}
    A->>DB: lock person · version 3 = 3 ✓ · UPDATE (version → 4) · audit
    A-->>T1: 200 {…, version: 4}
    T2->>A: PUT /api/entries/42 {…, version: 3}
    A->>DB: lock person · version 4 ≠ 3
    A-->>T2: 409 stale "Someone else changed this since you loaded it."
    T2->>A: GET /api/weeks/… (refetch: shows the newer copy)
```

### Submitting a week, and an admin reopening it

```mermaid
sequenceDiagram
    autonumber
    actor M as Member
    actor Ad as Admin
    participant A as App
    participant DB as Postgres

    M->>A: POST /api/weeks/2026-11-30/submit
    A->>DB: lock person · timesheet row OPEN or missing → SUBMITTED · audit SUBMIT
    A-->>M: 200 week {status: SUBMITTED, days[].editable: false}
    M->>A: POST /api/entries {date: 2026-12-01, …}
    A-->>M: 409 week_submitted

    Ad->>A: GET /api/admin/overview?from=…&to=…
    A-->>Ad: people × weeks, status, overdue
    Ad->>A: GET /api/weeks/2026-11-30?userId=7 (read-only view)
    Ad->>A: POST /api/admin/weeks/2026-11-30/reopen?userId=7 {reason}
    A->>DB: lock person · SUBMITTED? (409 not_submitted)<br/>whole week closed? (409 period_locked)<br/>→ OPEN · audit REOPEN with the reason
    A-->>Ad: 200 week {status: OPEN}
    M->>A: POST /api/entries … → 201 (changeable again)
```

### The timer

The timer is a row per person. Stopping it goes through the same service as typing an entry, so
every rule applies, and a refusal leaves the timer running.

```mermaid
sequenceDiagram
    autonumber
    actor U as Browser
    participant T as TimerService
    participant E as TimeEntryService
    participant DB as Postgres

    U->>T: POST /api/timer {projectId, taskId, note}
    T->>DB: lock person · already running? (409 timer_running)<br/>project and task active? · INSERT timers
    T-->>U: 201 {…, startedAt, now}
    Note over U: Reload or another tab:<br/>GET /api/timer → 200 (or 204 if none)<br/>elapsed = now − startedAt, by the server's clock

    U->>T: POST /api/timer/stop {date: the local day it started}
    T->>DB: BEGIN · lock person · the timer (409 no_timer)
    T->>T: date within a day of the server's? (400 bad_day)<br/>over 24 h and no duration? (409 timer_too_long)
    T->>E: create(entry: elapsed minutes, rounded up to 15)
    E->>DB: the usual checks · INSERT entry · audit
    alt logging refused (e.g. 409 week_submitted)
        E-->>T: refused
        T->>DB: ROLLBACK (timer still running)
        T-->>U: 409 with the reason
    else logged
        T->>DB: DELETE timers row · COMMIT
        T-->>U: 201 the new entry
    end
```

### Closing the books and exporting

```mermaid
sequenceDiagram
    autonumber
    actor Ad as Admin
    actor M as Member
    participant A as App
    participant DB as Postgres

    Ad->>A: PUT /api/admin/lock {lockedThrough: 2026-11-30, reason}
    A->>A: Not after today? (400 lock_in_future)
    A->>DB: Upsert the single period_lock row · audit LOCK (before, after, reason)
    A-->>Ad: 200 {lockedThrough, lockedBy, lockedAt}
    M->>A: PUT /api/entries/9 {date: 2026-11-28, …}
    A-->>M: 409 period_locked (admins too)

    Ad->>A: GET /api/admin/export.csv?from=2026-11-01&to=2026-11-30
    A->>DB: Entries in the period, people, projects, week statuses (3 queries)
    A-->>Ad: 200 text/csv, attachment, no-store<br/>BOM · one row per week, person, project · formulas defused
```

### Changing someone's access

A session remembers the role it signed in with, so a change ends the person's sessions.

```mermaid
sequenceDiagram
    autonumber
    actor Ad as Admin
    actor B as Bob's browser
    participant A as App
    participant DB as Postgres

    Ad->>A: POST /api/admin/people/7/deactivate
    A->>A: Not yourself? (409 cannot_change_yourself)
    A->>DB: lock person · active → false · audit UPDATE (before, after)
    A->>DB: Delete Bob's sessions (found by his sign-in subject)
    A-->>Ad: 200 {id: 7, active: false, …}
    B->>A: GET /api/weeks/… (old cookie)
    A-->>B: 401 signed_out → the page sends him to sign in
    B->>A: GET /login → provider → callback
    A-->>B: 302 /?signin_error=account_disabled (refused at sign-in)
```
