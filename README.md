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

Then open http://localhost:8080.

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
