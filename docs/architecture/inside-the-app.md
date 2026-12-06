# Inside the app

The layers of the React app and the Spring Boot backend. Part of the [architecture docs](../ARCHITECTURE.md).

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

---

[← Architecture](../ARCHITECTURE.md) · Previous: [Deployment on AWS](aws-deployment.md) · Next: [The data model](data-model.md)
