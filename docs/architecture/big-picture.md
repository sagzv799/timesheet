# The big picture

Who uses the app, its three parts, and what it talks to. Part of the [architecture docs](../ARCHITECTURE.md).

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

---

[← Architecture](../ARCHITECTURE.md) · Next: [Deployment on AWS](aws-deployment.md)
