# The data model

Every database table, its keys, and how the tables link. Part of the [architecture docs](../ARCHITECTURE.md).

Every table, its keys, and how they link. The schema is in
[`V2__core_schema.sql`](../../backend/src/main/resources/db/migration/V2__core_schema.sql); this is a
picture of it.

```mermaid
erDiagram
    users ||--o{ time_entries : "logs"
    users ||--o{ timesheets : "has a week in"
    users |o--o{ timesheets : "reopened (reopened_by)"
    users ||--o| timers : "runs"
    users ||--o| period_lock : "closed the books (locked_by)"
    users |o--o{ audit_log : "made the change (actor_id)"
    projects ||--o{ tasks : "has"
    projects ||--o{ time_entries : "logged against"
    projects ||--o{ timers : "running on"
    tasks ||--o{ time_entries : "logged against"
    tasks ||--o{ timers : "running on"

    users {
        bigint id PK
        text email UK "unique, ignoring case"
        text name
        text role "MEMBER or ADMIN"
        text oidc_issuer UK "unique together with oidc_subject"
        text oidc_subject UK
        boolean active "deactivated, never deleted"
        timestamptz created_at
    }
    projects {
        bigint id PK
        text code UK "ACME, NWIND-2"
        text name
        text client
        boolean billable
        timestamptz archived_at "null while active"
        timestamptz created_at
    }
    tasks {
        bigint id PK
        bigint project_id FK
        text name "unique within its project"
        timestamptz archived_at "null while active"
        timestamptz created_at
    }
    time_entries {
        bigint id PK
        bigint user_id FK
        bigint project_id FK
        bigint task_id FK "task_id + project_id must match a task"
        date work_date "a calendar day, no time zone"
        integer minutes "15 to 1440, in steps of 15"
        text note "up to 500 characters"
        bigint version "optimistic locking"
        timestamptz created_at
        timestamptz updated_at
    }
    timesheets {
        bigint id PK
        bigint user_id FK "unique together with week_start"
        date week_start "always a Monday"
        text status "OPEN or SUBMITTED"
        timestamptz submitted_at
        timestamptz reopened_at
        bigint reopened_by FK "set together with reopened_at"
    }
    timers {
        bigint user_id PK, FK "so one timer per person"
        bigint project_id FK
        bigint task_id FK "task_id + project_id must match a task"
        text note
        timestamptz started_at
    }
    period_lock {
        smallint id PK "always 1: a single row"
        date locked_through "the books are closed up to here"
        bigint locked_by FK
        timestamptz locked_at
    }
    audit_log {
        bigint id PK
        bigint actor_id FK "null when the system did it"
        text entity "which table"
        bigint entity_id "which row, not a foreign key"
        text action "CREATE, UPDATE, DELETE, SUBMIT, REOPEN, LOCK"
        jsonb before_json
        jsonb after_json
        timestamptz at
    }
```

How to read the line ends: `||` is exactly one, `|o` (or `o|`) zero or one, and `o{` zero or more. So
one person has any number of entries and at most one running timer, and a week may or may not have been
reopened by someone.

A few things the picture can't say on its own:

- **A task must belong to the entry's project, and the database checks it.** `tasks` has a second unique
  key on `(id, project_id)`, and `time_entries` and `timers` point at that pair rather than at `id`
  alone. An entry for ACME can't be filed under another project's task, whatever the code does.
- **Weeks and entries aren't linked by a key.** A `timesheets` row is matched to its entries by person
  and date: the entries whose `work_date` falls in the seven days from `week_start`. Entries have no
  status of their own; whether one can change comes from its week and the period lock.
- **Nothing an entry points at is ever deleted.** People are deactivated (`active`), projects and tasks
  archived (`archived_at`). The one thing that really is deleted is an entry, and its last state lives
  on in `audit_log`.
- **`audit_log` can only grow.** A trigger refuses every UPDATE and DELETE on it, even from the app's own
  database user. `entity` and `entity_id` say which row a change was to. They're deliberately not a
  foreign key, so the record of a deleted entry stays.
- **`period_lock` has at most one row.** No row means nothing is closed yet.

Spring Session keeps signed-in sessions in two tables of its own
([`V1__spring_session.sql`](../../backend/src/main/resources/db/migration/V1__spring_session.sql)), linked
to nothing above:

```mermaid
erDiagram
    spring_session ||--o{ spring_session_attributes : "holds"

    spring_session {
        char primary_id PK
        char session_id UK "the id in the session cookie"
        bigint creation_time
        bigint last_access_time
        int max_inactive_interval
        bigint expiry_time
        varchar principal_name
    }
    spring_session_attributes {
        char session_primary_id PK, FK "deleted with its session"
        varchar attribute_name PK
        bytea attribute_bytes
    }
```

---

[← Architecture](../ARCHITECTURE.md) · Previous: [Inside the app](inside-the-app.md) · Next: [From commit to production](release-pipeline.md)
