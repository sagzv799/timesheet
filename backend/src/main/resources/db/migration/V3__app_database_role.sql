-- The role the running app connects as (in AWS). Migrations run as the database owner; the app only
-- needs to read and write rows. So even a bug or an injection in the app can't drop a table, change
-- the schema, or rewrite the audit trail.
--
-- The role is created everywhere (so tests can prove what it can and can't do), but NOLOGIN: it only
-- gets a password where the app is configured to use it (the aws profile sets one at startup).
-- Locally the app keeps using the Compose database user.

DO $$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'timesheet_app') THEN
        CREATE ROLE timesheet_app NOLOGIN;
    END IF;
END
$$;

GRANT USAGE ON SCHEMA public TO timesheet_app;

-- Rows in every table that exists now...
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO timesheet_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO timesheet_app;

-- ...and in every table later migrations create (they run as the same owner).
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO timesheet_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO timesheet_app;

-- The audit log: add and read, never change or remove. Backs up the trigger from V2, and unlike the
-- trigger it also stops TRUNCATE (which the app never had: only the table owner can truncate).
REVOKE UPDATE, DELETE ON audit_log FROM timesheet_app;

-- Flyway's own bookkeeping is none of the app's business.
REVOKE ALL ON flyway_schema_history FROM timesheet_app;
