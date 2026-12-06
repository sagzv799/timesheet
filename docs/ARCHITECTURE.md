# Architecture

How the timesheet app is put together: who uses it, what runs where, what's inside the app, and how a
change gets to production. For the API itself see [API.md](API.md); for the reasoning behind each
choice, [DECISIONS.md](DECISIONS.md).

![AWS architecture: CloudFront, load balancer, ECS Fargate and RDS in a VPC, with Cognito, ECR, Secrets Manager, Parameter Store, CloudWatch, and the GitHub Actions release pipeline](architecture.svg)

The diagram above is [`architecture.drawio`](architecture.drawio), drawn with the official AWS icons.
To edit it, open it in [draw.io](https://app.diagrams.net) (or the desktop app or VS Code extension), or
import it into Lucidchart (**File → Import → draw.io**). After editing, export `architecture.svg` and
`architecture.png` again. The Mermaid diagrams below show the same system from other angles.

**In one sentence:** a single Spring Boot service that serves both the React app and its JSON API from
one origin, with Postgres for everything it keeps, sign-in delegated to an OpenID Connect provider,
running as one container on AWS behind CloudFront, and released by pushing a git tag.

## The big picture

```mermaid
flowchart LR
    member(["Member<br/>(consultant)"])
    admin(["Admin<br/>(finance / office)"])

    subgraph app["Timesheet"]
        spa["Web app<br/>React, in the browser"]
        api["Backend<br/>Spring Boot: API, sign-in, rules"]
        db[("Postgres<br/>entries, weeks, people,<br/>projects, audit log, sessions")]
    end

    idp["Identity provider<br/>Cognito (AWS) · Keycloak (local)"]
    sheet["Spreadsheet<br/>(CSV export)"]

    member -- "logs time, submits weeks" --> spa
    admin -- "overview, reopen, close books,<br/>people, projects" --> spa
    spa -- "JSON over HTTPS,<br/>session cookie + CSRF header" --> api
    api -- "SQL over TLS" --> db
    member & admin -. "sign in" .-> idp
    api -. "OpenID Connect<br/>(code + PKCE)" .-> idp
    api -- "CSV download" --> sheet
```

- **One deployable.** Maven builds the React app into the Spring Boot jar, so the page and the API share
  one origin: no CORS, and the session cookie just works.
- **The backend holds the session; the browser holds no tokens.** Sign-in is a redirect to the
  identity provider and back; after that the browser has an HttpOnly cookie and a CSRF token.
- **Postgres is the only state.** Including sessions (so deploys don't sign anyone out) and the
  append-only audit log.

## Deployment on AWS

```mermaid
flowchart TB
    browser(["Browser"])
    cognito["Cognito user pool<br/>hosted sign-in · invite-only<br/>optional two-factor"]

    subgraph edge["Edge"]
        cf["CloudFront<br/>HTTPS · security headers<br/>caches /assets only<br/>adds a secret origin header"]
    end

    subgraph vpc["VPC · us-east-1 · two availability zones"]
        subgraph public["Public subnets"]
            alb["Application Load Balancer<br/>:80, only from CloudFront's addresses<br/>403 without the secret header"]
            task["ECS Fargate task<br/>1 × ARM, 0.5 vCPU / 1 GB<br/>Spring Boot + React<br/>rolling deploys, auto rollback"]
        end
        subgraph private["Private subnets (no internet route)"]
            rds[("RDS Postgres 17<br/>db.t4g.micro, encrypted<br/>TLS required · 7-day backups<br/>deletion protection")]
        end
    end

    subgraph regional["Regional AWS services the task uses"]
        direction LR
        ecr["ECR<br/>images, immutable tags"]
        secrets["Secrets Manager<br/>DB passwords<br/>Cognito client secret"]
        ssm["Parameter Store<br/>admin emails"]
        logs["CloudWatch Logs<br/>30 days"]
    end

    browser -- "HTTPS" --> cf
    browser -- "sign in" --> cognito
    cf -- "HTTP + secret header" --> alb
    alb -- ":8080, readiness checked" --> task
    task -- ":5432 TLS (verify-full)<br/>as timesheet_app" --> rds
    task -- "HTTPS: token exchange" --> cognito
    task -. "HTTPS: image and secrets at start,<br/>logs while running" .-> regional
```

**Each security group opens one door:** CloudFront → load balancer (80), load balancer → app (8080),
app → database (5432). The app's only other way out is HTTPS (ECR, Secrets Manager, Cognito,
CloudWatch). The database group has no way out at all.

**Why it's shaped like this**

- **CloudFront in front** gives HTTPS on its own certificate, so there's no domain or certificate to
  manage. The load balancer accepts only CloudFront's addresses *and* a secret header, because other
  CloudFront customers share those addresses.
- **No NAT gateway.** The container has a public IP so it can reach AWS services directly; its
  security group only lets the load balancer in, so the IP doesn't make it reachable. That saves about
  $32 a month.
- **One task, single-AZ database.** About 40 people logging time is a tiny load. A second task or a
  Multi-AZ standby would double the cost to survive an AWS zone failure, which a timesheet can sit out.
- **Least privilege in the database:** migrations run as the owner; the app connects as
  `timesheet_app`, which can read and write rows but can't change the schema, TRUNCATE, or UPDATE or
  DELETE the audit log.
- **No secrets in the image, the task definition, Terraform outputs or logs.** ECS injects them from
  Secrets Manager when the container starts. The app itself has no AWS permissions.
- **Cost:** about $57 a month (load balancer ~$17, public IPv4 ~$11, Fargate ~$14, RDS ~$14).
  A budget alert, set up by hand outside Terraform, watches it.

## Inside the app

```mermaid
flowchart TB
    subgraph browser["Browser: React + TypeScript (Vite)"]
        direction LR
        screens["Screens<br/>week grid · quick add · entry panel<br/>header timer · admin pages"]
        hooks["Typed API hooks<br/>TanStack Query: caching,<br/>refetch after every change"]
        client["api() client<br/>CSRF header · problem → ApiError"]
        screens --> hooks --> client
    end

    subgraph spring["Spring Boot 4 · Java 21"]
        direction TB
        filters["Security filter chain<br/>session · CSRF · roles by URL<br/>OIDC sign-in (SignInPolicy) · PublicUrlFilter"]
        controllers["Controllers<br/>HTTP only: validate, map, status codes"]
        services["Services, one package per feature<br/>entry · timesheet · timer · project · lock · user · admin<br/>own the transaction and the per-person lock"]
        rules["rules (plain Java)<br/>EditPolicy · Durations · WeekMath"]
        audit["AuditLog<br/>same transaction, append-only"]
        repos["Repositories<br/>Spring Data JPA, entities link by id"]
        errors["ApiExceptionHandler<br/>RFC 9457 problems with a code"]
        filters --> controllers --> services
        services --> rules
        services --> audit
        services --> repos
        controllers -. "refusals" .-> errors
    end

    subgraph pg["Postgres"]
        direction LR
        tables[("users · projects · tasks<br/>time_entries · timesheets<br/>timers · period_lock")]
        auditlog[("audit_log<br/>trigger: no UPDATE / DELETE")]
        sessions[("spring_session")]
    end

    client -- "/api/** JSON" --> filters
    repos --> tables
    audit --> auditlog
    filters -. "session store" .-> sessions
```

- **The rules that would hurt to get wrong are plain Java** in `rules`, with no Spring, so they're fast
  to test exhaustively. `EditPolicy` is the single place that decides who can change what: ownership,
  the books-closed date, submitted weeks.
- **Every write has the same shape:** lock the person's row (one person's writes happen one at a
  time), check the rules, make the change, write its audit row, commit. All in one transaction.
- **Features don't reach into each other's tables.** The timer, for example, logs time by calling the
  same service as typing an entry, so it inherits every rule instead of repeating them.
- **Flyway owns the schema** (migrations V1 to V3); Hibernate only validates against it. The database
  enforces what it can itself: 15-minute multiples, a task belonging to its project, one timesheet per
  week, one timer per person, one lock row.
- **The API describes itself:** an OpenAPI document generated from the controllers, at `/api/docs`.

## From commit to production

```mermaid
flowchart LR
    dev(["Developer"])
    pr["Pull request"]

    subgraph gha["GitHub Actions"]
        ci["CI<br/>backend tests (Testcontainers)<br/>frontend lint · types · tests<br/>ARM image build<br/>Terraform fmt · validate · plan"]
        release["Release (on a v* tag)<br/>CI again on the tagged commit<br/>build + push image<br/>terraform apply -var image_tag<br/>smoke test"]
    end

    subgraph aws["AWS"]
        roles["IAM roles via GitHub OIDC<br/>plan: read-only<br/>deploy: production environment only"]
        state[("S3<br/>Terraform state<br/>versioned, encrypted")]
        ecr2["ECR"]
        ecs2["ECS rolling deploy<br/>new task healthy → old one stops<br/>never healthy → rolled back"]
        live["Live site<br/>/actuator/info reports the version"]
    end

    dev --> pr --> ci
    dev -- "git tag v1.2.3 && git push" --> release
    ci & release -- "short-lived token" --> roles
    release --> ecr2
    release -- "plan / apply" --> state
    release --> ecs2 --> live
    release -. "fails unless the new<br/>version is live and UP" .-> live
```

- **No stored AWS keys.** GitHub signs in to AWS with a short-lived token; the roles trust only this
  repository (by its immutable ids). Pull requests get a read-only role that can only plan.
- **The image tag is the only thing that changes between releases**, and it's an ordinary Terraform
  variable, so the app and the infrastructure deploy the same way.
- **Rolling back** is re-running an older tag's release: its image is still in ECR.

## Running it locally

```mermaid
flowchart LR
    browser(["Browser"])
    subgraph compose["docker compose up --build"]
        app["app :8080<br/>Spring Boot + React<br/>profiles: local, seed"]
        kc["keycloak :8081<br/>realm 'timesheet'<br/>alice · bob · dana · eve"]
        pg[("postgres :5433<br/>sample data")]
    end
    browser --> app
    browser -- "sign in" --> kc
    app -- "token exchange<br/>(keycloak:8080 inside Docker)" --> kc
    app --> pg
```

The same image runs locally and in AWS; only configuration differs (the `local` profile points
sign-in at Keycloak and loads sample data; the `aws` profile points it at Cognito and turns on
secure cookies and the fixed public address). For frontend work, `npm run dev` serves the React app
on :5173 and forwards API calls to :8080.

## What's deliberately not here

- **A second app instance or Multi-AZ database**: high availability for ~40 users costs more than a
  rare outage of a timesheet does.
- **A NAT gateway, private VPC endpoints, WAF, flow logs**: each costs money every month for little
  benefit at this size; noted in DECISIONS.md with what would change the call.
- **A message queue, cache or separate frontend hosting**: nothing in the workload needs them, and
  each would be another moving part to run.
- **Monitoring beyond logs and a budget alert**: error-rate and uptime alarms are the first thing
  I'd add.
