# Decisions

A running log of choices and why. The README will summarise these at the end.

## Stack

- **Spring Boot 4.2 on Java 21, built with Maven.** Mature security and OIDC support, Flyway, and
  Testcontainers all work out of the box.
- **React + Vite + TypeScript** for the UI. Linting is oxlint (what the Vite template ships with now);
  tests are Vitest + Testing Library.
- **Postgres 17** everywhere: Docker Compose locally, a real container in tests, RDS in AWS. Same database
  in all three places means no "works on H2" surprises.

## One deployable

Maven builds the React app (with a pinned Node, so nobody needs Node installed to package it) and puts it
inside the Spring Boot jar. Spring serves the page and the API from the same origin.

- No CORS setup, and the session cookie just works.
- One container to build, ship and roll back.
- Deep links (`/weeks/2026-12-07`) fall back to `index.html`, but `/api`, `/actuator` and the sign-in
  paths never do: an unknown API path must stay a 404, not quietly return HTML.
- Hashed assets under `/assets` are cached for a year; `index.html` is `no-cache` so a new release shows
  up on the next page load.

For day-to-day frontend work, `npm run dev` runs Vite on :5173 and forwards backend paths to :8080.

## Schema ownership

Flyway owns every table, including Spring Session's (`V1__spring_session.sql`). Hibernate is set to
`validate` only, so it can never change the schema behind our backs.

## Security baseline (until Phase 2)

Health check and static files are public. Anything under `/api` or other actuator endpoints needs a
signed-in user, and an API call that isn't signed in gets a plain `401`, never a redirect to a login page
(a redirect is useless to `fetch`).

## Tests in the image build

The Docker build packages but doesn't run tests: the tests need Docker themselves (Testcontainers), and
CI already runs them before it builds the image.
