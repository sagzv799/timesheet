# Timesheet

A small timesheet app for a ~40-person consultancy: log time against projects and tasks, submit your week,
and let admins see everyone's weeks and export totals.

> Work in progress. The plan is in [docs/PLAN.md](docs/PLAN.md) and the reasoning behind each choice is in
> [docs/DECISIONS.md](docs/DECISIONS.md).

## Run it

You need Docker.

```bash
docker compose up --build
```

Then open http://localhost:8080. You'll be sent to a local sign-in page (Keycloak, standing in for
Google Workspace). The test accounts:

| Username / password | Who | What happens |
|---|---|---|
| `alice` / `alice` | Alice Martin, member | Signs in; has two weeks of sample entries |
| `bob` / `bob` | Bob Okafor, member | Signs in; last week not submitted yet |
| `dana` / `dana` | Dana Reyes, admin | Signs in with the admin role |
| `eve` / `eve` | Outside the company domain | Refused, with an explanation |

`docker compose down -v` resets the database and sample data.

## Develop

Backend (needs Java 21 and Docker for the tests):

```bash
cd backend && ./mvnw verify
```

Frontend (needs Node 22+):

```bash
cd frontend && npm install && npm run dev
```

The dev server runs on http://localhost:5173 and forwards API calls to the backend on :8080.
