# Build plan

Timesheet app: Spring Boot (Maven) + React/Vite, Postgres, Amazon Cognito sign-in in AWS (Keycloak locally),
deployed to AWS with Terraform and GitHub Actions.

Each step lists **what we build** and **how we check it**. At the end of every phase we stop,
review, and decide whether to commit.

---

## Phase 0 — Skeleton

| # | Build | Check |
|---|---|---|
| 0.1 | Repo layout: `backend/`, `frontend/`, `infra/`, `.github/workflows/`, `docs/`; `.gitignore`, `.editorconfig` | Layout reviewed |
| 0.2 | Spring Boot app with the Maven wrapper (Java 21+): web, security, oauth2-client, data-jpa, validation, actuator, flyway, postgres | `./mvnw verify` passes; app-starts test against a test Postgres |
| 0.3 | React + Vite + TypeScript app with ESLint and Vitest; dev server sends `/api` requests to `:8080` | `npm run lint`, `npm test`, `npm run build` pass |
| 0.4 | One deployable: Maven builds the frontend into the jar; Spring serves it and sends unknown page paths to `index.html` | `java -jar` shows the page at `localhost:8080` |
| 0.5 | Multi-stage `Dockerfile`; `docker-compose.yml` with Postgres, Keycloak, app | `docker compose up` → `/actuator/health` is UP |
| 0.6 | `ci.yml`: backend verify, frontend lint/test/build, Docker build on PRs and `main` | Green run (needs a push, so we ask first) |
| 0.7 | `docs/DECISIONS.md` started; README stub with the run command | Reviewed |

## Phase 1 — Domain and data

| # | Build | Check |
|---|---|---|
| 1.1 | Flyway `V1` schema: users, projects, tasks, time_entries (with `version` for optimistic locking), timesheets, timers, period_lock, audit_log; checks: `minutes > 0`, `minutes % 15 = 0`, one timesheet per user per week, one timer per user, one lock row | Migration tests on a test Postgres; constraint tests insert bad rows |
| 1.2 | JPA entities + repositories | Repository tests |
| 1.3 | Plain Java business rules (no Spring): `WeekMath` (Monday start, week of a date), `DurationParser` (`1.5`, `1:30`, `90m` → minutes, rounded up to 15), `EditPolicy` (may this actor change an entry on this date, given week status and lock date?) | Unit tests incl. year boundaries, week 53, 0/negative/over-24h input |
| 1.4 | `AuditLog` writer: before/after JSON in the same transaction as the change | Test: a rolled-back change leaves no audit row |
| 1.5 | Sample data for local runs only (projects, tasks, a few entries) | Shows up after `docker compose up` |

## Phase 2 — Login

| # | Build | Check |
|---|---|---|
| 2.1 | Keycloak realm file: `timesheet` realm, app client, users `alice`, `bob` (members), `admin` | Can sign in to Keycloak locally |
| 2.2 | Spring Security `oauth2Login`, provider chosen by profile (Keycloak local, Cognito in AWS); only the company email domain is let in | Sign-in round trip in the browser |
| 2.3 | User created on first sign-in, matched by issuer + subject; first admins come from an email list in config; deactivated users blocked | Integration tests |
| 2.4 | Sessions in Postgres (Spring Session JDBC), secure cookie flags, CSRF token for the SPA, logout | Tests: API returns 401 JSON (not a redirect) when signed out; POST without CSRF token is rejected |
| 2.5 | `GET /api/me`; member vs admin route rules | MockMvc tests with `oidcLogin()` |
| 2.6 | Frontend: redirect to sign-in, show current user, logout button | Manual check |

## Phase 3 — AWS and release pipeline

| # | Build | Check |
|---|---|---|
| 3.1 | `infra/bootstrap`: S3 state bucket (versioned, encrypted, lock file), GitHub login provider for AWS, deploy role limited to this repo's `main` and version tags | **You run it once**; outputs the role ARN |
| 3.2 | Network: VPC, 2 public + 2 private subnets, security groups (app accepts traffic only from the load balancer) | `terraform plan` |
| 3.3 | Database: RDS Postgres (smallest size), private, encrypted, 7-day backups, password managed in Secrets Manager | `terraform plan` |
| 3.4 | App: ECR repo with old-image cleanup, ECS cluster, task definition with secrets, service with automatic rollback, load balancer checking `/actuator/health`, CloudWatch logs | `terraform plan` |
| 3.5 | CloudFront in front of the load balancer (no caching for `/api`, passes cookies; load balancer only accepts CloudFront traffic) | HTTPS URL reachable after apply |
| 3.6 | Sign-in in AWS: a Cognito user pool (self-sign-up off), hosted sign-in page and app client, wired to the CloudFront URL; first user added. *Changed from Google: no Workspace domain, and Cognito keeps it all in one AWS account* | App boots with the `aws` profile in a test |
| 3.7 | `ci.yml` adds Terraform fmt/validate/plan; `release.yml` on tag `v*`: build and push image, `terraform apply` with the image tag, wait for ECS to settle, call the health check | Workflows reviewed |
| 3.8 | First release `v0.1.0` | Live; smoke test passed; migrations ran on RDS |

## Phase 4 — Core API

Step 4.5 (one error format) is done first: every other step returns errors in it.

| # | Build | Check |
|---|---|---|
| 4.1 | Projects/tasks: list active ones for everyone; admin create/edit/archive | API tests |
| 4.2 | Time entries create/edit/delete, through `EditPolicy` and writing to the audit log | Tests: blocked when week submitted, date locked, entry belongs to someone else, project archived, minutes not a multiple of 15, day over 24h |
| 4.3 | `GET /api/weeks/{monday}`: entries, totals per day and per project, status | Totals tests |
| 4.4 | Submit own week; admin reopen with a reason; both audited | Tests incl. submitting twice, reopening an open week |
| 4.5 | One error format for all API errors (`application/problem+json`) | Tests |
| 4.6 | Optimistic locking: editing a stale entry returns 409 (built in 4.2); concurrent writes per person serialised | Concurrency test, also run with the lock removed to prove it fails |

## Phase 5 — Week view screens

| # | Build | Check |
|---|---|---|
| 5.1 | Typed API client, data fetching with React Query | Unit tests |
| 5.2 | Week grid: project/task rows, Mon–Sun columns, totals, previous/next week | Manual check |
| 5.3 | Add/edit/delete entry; read-only when submitted or locked | Component tests |
| 5.4 | Quick-add line (`ACME/dev 1.5 fixed login`) with autocomplete | Parser unit tests |
| 5.5 | Keyboard shortcuts: `n` new, arrows move, `Enter` edit, `Del` delete, `[` `]` change week, `?` help | Manual check |
| 5.6 | Submit week, with a confirmation that shows the total | Manual check |

## Phase 6 — Admin

| # | Build | Check |
|---|---|---|
| 6.1 | Overview API: every user × week in a date range, with totals and status | Tests |
| 6.2 | CSV export of totals per user / project / week; hours with 2 decimals from minutes; escaping and spreadsheet-formula guarding | Tests |
| 6.3 | Reopen a week from the admin screen | Manual check |
| 6.4 | "Books closed through" date: set by admin, audited; blocks edits and submits on or before it | Tests |
| 6.5 | Admin screens: overview, export, lock date, projects/tasks | Manual check |
| 6.6 | People: change role, deactivate and reactivate; takes effect at once by ending their sessions; never yourself | Tests |

## Phase 7 — Extras

| # | Build | Check |
|---|---|---|
| 7.1 | Timer API: start, stop → entry rounded up to 15 min; one per user; survives page reloads | Tests |
| 7.2 | Timer in the header, `s` toggles it (`t` was already "this week") | Manual check |
| 7.3 | Polish: empty states, error messages, accessibility pass | Manual check |

## Phase 8 — README and finish

| # | Build | Check |
|---|---|---|
| 8.1 | README: decisions, what was cut and why, pushback on the spec, how to run, how to deploy | Reviewed |
| 8.2 | Fresh clone → `docker compose up` from scratch | Works with no extra steps |
| 8.3 | Release `v1.0.0` | Live on AWS |
