# Running it locally

How the pieces run on a laptop. Part of the [architecture docs](../ARCHITECTURE.md).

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
secure cookies and the fixed public address).

For day-to-day work, only Postgres and Keycloak run in Docker. The backend and frontend run on their
own, so changes show up without rebuilding an image:

```mermaid
flowchart LR
    browser(["Browser"])
    subgraph laptop["On your machine"]
        vite["Vite :5173<br/>React, reloads on save"]
        boot["Spring Boot :8080<br/>./mvnw spring-boot:run<br/>profiles: local, seed"]
    end
    subgraph compose["docker compose up -d postgres keycloak"]
        kc["keycloak :8081"]
        pg[("postgres :5433")]
    end
    browser --> vite
    vite -- "/api, /login, /oauth2, /logout<br/>(passes the browser's host along)" --> boot
    browser -- "sign in" --> kc
    boot -- "token exchange" --> kc
    boot --> pg
```

Open http://localhost:5173, not :8080. The step-by-step guide is in the README's
[Working on it](../../README.md#working-on-it) section.

---

[← Architecture](../ARCHITECTURE.md) · Previous: [From commit to production](release-pipeline.md)
