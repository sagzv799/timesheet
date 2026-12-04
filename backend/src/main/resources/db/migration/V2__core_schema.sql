-- Core timesheet schema.
--
-- Ground rules:
--   * Time is whole minutes, never decimal hours, so totals never drift.
--   * work_date is a plain calendar date: Tuesday's hours are Tuesday's, whatever the time zone.
--   * Nothing that entries point at is ever deleted: users are deactivated, projects and tasks archived.
--   * Rules the database can enforce on a single row live here, not only in Java.

-- ---------------------------------------------------------------------------
-- People
-- ---------------------------------------------------------------------------
create table users (
    id            bigint generated always as identity primary key,
    email         text        not null,
    name          text        not null,
    role          text        not null default 'MEMBER',
    -- Who vouched for this person: the sign-in provider (issuer) and its id for them (subject).
    oidc_issuer   text        not null,
    oidc_subject  text        not null,
    active        boolean     not null default true,
    created_at    timestamptz not null default now(),

    constraint users_role_valid     check (role in ('MEMBER', 'ADMIN')),
    constraint users_identity_unique unique (oidc_issuer, oidc_subject)
);
-- Case-insensitive: Alice@Firm.com and alice@firm.com are the same person.
create unique index users_email_unique on users (lower(email));

-- ---------------------------------------------------------------------------
-- What time is logged against
-- ---------------------------------------------------------------------------
create table projects (
    id           bigint generated always as identity primary key,
    code         text        not null,
    name         text        not null,
    client       text        not null,
    billable     boolean     not null default true,
    archived_at  timestamptz,
    created_at   timestamptz not null default now(),

    constraint projects_code_unique unique (code),
    -- Short, typeable codes for keyboard entry: ACME, NWIND-2.
    constraint projects_code_format check (code ~ '^[A-Z0-9][A-Z0-9-]{1,19}$')
);

create table tasks (
    id           bigint generated always as identity primary key,
    project_id   bigint      not null references projects (id),
    name         text        not null,
    archived_at  timestamptz,
    created_at   timestamptz not null default now(),

    constraint tasks_name_unique_per_project unique (project_id, name),
    -- Target for the composite foreign keys below: lets the database check that a
    -- task really belongs to the project an entry or timer names.
    constraint tasks_id_project_unique unique (id, project_id)
);

-- ---------------------------------------------------------------------------
-- Time entries
-- ---------------------------------------------------------------------------
create table time_entries (
    id          bigint generated always as identity primary key,
    user_id     bigint      not null references users (id),
    project_id  bigint      not null references projects (id),
    task_id     bigint      not null,
    work_date   date        not null,
    minutes     integer     not null,
    note        text        not null default '',
    -- Optimistic locking: a stale edit gets a 409 instead of silently overwriting.
    version     bigint      not null default 0,
    created_at  timestamptz not null default now(),
    updated_at  timestamptz not null default now(),

    constraint time_entries_task_in_project
        foreign key (task_id, project_id) references tasks (id, project_id),
    -- Billing unit is 15 minutes; one entry can't exceed a day.
    constraint time_entries_minutes_valid
        check (minutes > 0 and minutes <= 1440 and minutes % 15 = 0),
    constraint time_entries_note_length check (char_length(note) <= 500)
);
-- The week view and the admin overview both read "this user's entries in this date range".
create index time_entries_user_date on time_entries (user_id, work_date);
create index time_entries_work_date on time_entries (work_date);

-- ---------------------------------------------------------------------------
-- Weekly timesheet status
-- ---------------------------------------------------------------------------
-- One row per user per week, created when the week is first touched. Entries carry no status:
-- whether an entry can change comes from its week's status and the period lock.
create table timesheets (
    id            bigint generated always as identity primary key,
    user_id       bigint      not null references users (id),
    week_start    date        not null,
    status        text        not null default 'OPEN',
    submitted_at  timestamptz,
    reopened_at   timestamptz,
    reopened_by   bigint      references users (id),

    constraint timesheets_user_week_unique unique (user_id, week_start),
    constraint timesheets_week_starts_monday check (extract(isodow from week_start) = 1),
    constraint timesheets_status_valid check (status in ('OPEN', 'SUBMITTED')),
    constraint timesheets_submitted_has_time check (status <> 'SUBMITTED' or submitted_at is not null),
    constraint timesheets_reopen_complete check ((reopened_at is null) = (reopened_by is null))
);

-- ---------------------------------------------------------------------------
-- Running timer: at most one per person (user_id is the primary key)
-- ---------------------------------------------------------------------------
create table timers (
    user_id     bigint      primary key references users (id),
    project_id  bigint      not null references projects (id),
    task_id     bigint      not null,
    note        text        not null default '',
    started_at  timestamptz not null,

    constraint timers_task_in_project
        foreign key (task_id, project_id) references tasks (id, project_id),
    constraint timers_note_length check (char_length(note) <= 500)
);

-- ---------------------------------------------------------------------------
-- Period lock: "books closed through" a date. A single row; no row means nothing is locked.
-- ---------------------------------------------------------------------------
create table period_lock (
    id              smallint    primary key default 1,
    locked_through  date        not null,
    locked_by       bigint      not null references users (id),
    locked_at       timestamptz not null default now(),

    constraint period_lock_single_row check (id = 1)
);

-- ---------------------------------------------------------------------------
-- Audit log: append-only record of every change, written in the same transaction as the change.
-- ---------------------------------------------------------------------------
create table audit_log (
    id           bigint generated always as identity primary key,
    -- Null actor = the system itself (for example creating a user on first sign-in).
    actor_id     bigint      references users (id),
    entity       text        not null,
    entity_id    bigint      not null,
    action       text        not null,
    before_json  jsonb,
    after_json   jsonb,
    at           timestamptz not null default now(),

    constraint audit_log_action_valid
        check (action in ('CREATE', 'UPDATE', 'DELETE', 'SUBMIT', 'REOPEN', 'LOCK'))
);
create index audit_log_entity on audit_log (entity, entity_id);
create index audit_log_at on audit_log (at);

-- A history you can rewrite isn't a history. Block UPDATE and DELETE on audit rows,
-- even from the application's own database user.
create function audit_log_is_append_only() returns trigger
language plpgsql as $$
begin
    raise exception 'audit_log is append-only (% blocked)', tg_op
        -- An integrity violation (SQLSTATE class 23), so it surfaces like the other rules here.
        using errcode = 'restrict_violation';
end;
$$;

create trigger audit_log_no_update_or_delete
    before update or delete on audit_log
    for each row execute function audit_log_is_append_only();
