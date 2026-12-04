-- Sample data for local runs only. Loaded when the `local` profile is on (docker compose turns it on);
-- never in tests or AWS, because db/seed isn't on Flyway's path there.
--
-- A repeatable migration: Flyway runs it after the real migrations, and again only if this file
-- changes. Every insert skips rows that already exist, so running it twice is harmless.
--
-- Entry dates are relative to the day the database was first seeded, so the week view has data in
-- the current and previous week. `docker compose down -v` gives you a fresh copy.

-- People. The subjects are the fixed user ids in keycloak/timesheet-realm.json (Phase 2), so signing
-- in locally as alice lands on this alice.
insert into users (email, name, role, oidc_issuer, oidc_subject) values
    ('alice@firm.test', 'Alice Martin', 'MEMBER', 'http://localhost:8081/realms/timesheet', '11111111-1111-4111-8111-111111111111'),
    ('bob@firm.test',   'Bob Okafor',   'MEMBER', 'http://localhost:8081/realms/timesheet', '22222222-2222-4222-8222-222222222222'),
    ('dana@firm.test',  'Dana Reyes',   'ADMIN',  'http://localhost:8081/realms/timesheet', '33333333-3333-4333-8333-333333333333')
on conflict do nothing;

insert into projects (code, name, client, billable) values
    ('ACME',     'Website rebuild', 'Acme Corp',        true),
    ('GLOBEX',   'Data migration',  'Globex',           true),
    ('INTERNAL', 'Internal',        'Firm (non-billable)', false)
on conflict do nothing;

-- An archived project, to show that it doesn't appear in the pickers.
insert into projects (code, name, client, billable, archived_at) values
    ('INITECH', 'TPS reports', 'Initech', true, now() - interval '60 days')
on conflict do nothing;

insert into tasks (project_id, name)
select p.id, t.name
from (values
        ('ACME', 'Development'), ('ACME', 'Design'), ('ACME', 'Meetings'),
        ('GLOBEX', 'Data migration'), ('GLOBEX', 'Support'),
        ('INTERNAL', 'Training'), ('INTERNAL', 'Admin'),
        ('INITECH', 'Reporting')
     ) as t(code, name)
join projects p on p.code = t.code
on conflict do nothing;

-- Entries. Only seeded for someone who has none yet, so a rerun never doubles them.
with this_week as (select date_trunc('week', current_date)::date as monday),
seed(email, week_offset, day_offset, code, task, minutes, note) as (values
    -- Alice, last week: a full, submitted week
    ('alice@firm.test', -1, 0, 'ACME',     'Development',    420, 'Checkout flow'),
    ('alice@firm.test', -1, 0, 'ACME',     'Meetings',        60, 'Sprint planning'),
    ('alice@firm.test', -1, 1, 'ACME',     'Development',    480, 'Checkout flow'),
    ('alice@firm.test', -1, 2, 'ACME',     'Design',         240, 'Cart page review'),
    ('alice@firm.test', -1, 2, 'GLOBEX',   'Support',        240, 'Import job failing'),
    ('alice@firm.test', -1, 3, 'ACME',     'Development',    480, ''),
    ('alice@firm.test', -1, 4, 'ACME',     'Development',    420, 'Payment provider sandbox'),
    ('alice@firm.test', -1, 4, 'INTERNAL', 'Admin',           60, 'Expenses'),
    -- Alice, this week: in progress
    ('alice@firm.test',  0, 0, 'ACME',     'Development',    450, 'Order history'),
    ('alice@firm.test',  0, 1, 'ACME',     'Meetings',        45, 'Standup + client call'),
    ('alice@firm.test',  0, 1, 'ACME',     'Development',    405, 'Order history'),
    -- Bob, last week: not submitted yet (shows up as missing for the admin)
    ('bob@firm.test',   -1, 0, 'GLOBEX',   'Data migration', 480, 'Customer table'),
    ('bob@firm.test',   -1, 1, 'GLOBEX',   'Data migration', 465, 'Customer table'),
    ('bob@firm.test',   -1, 2, 'INTERNAL', 'Training',       240, 'Postgres course'),
    ('bob@firm.test',   -1, 2, 'GLOBEX',   'Support',        210, ''),
    -- Bob, this week
    ('bob@firm.test',    0, 0, 'GLOBEX',   'Data migration', 300, 'Orders table')
)
insert into time_entries (user_id, project_id, task_id, work_date, minutes, note)
select u.id, p.id, t.id, w.monday + (s.week_offset * 7 + s.day_offset), s.minutes, s.note
from seed s
cross join this_week w
join users u on u.email = s.email
join projects p on p.code = s.code
join tasks t on t.project_id = p.id and t.name = s.task
where not exists (select 1 from time_entries e where e.user_id = u.id);

-- Alice submitted last week.
insert into timesheets (user_id, week_start, status, submitted_at)
select u.id, date_trunc('week', current_date)::date - 7, 'SUBMITTED', now() - interval '3 days'
from users u
where u.email = 'alice@firm.test'
on conflict do nothing;
