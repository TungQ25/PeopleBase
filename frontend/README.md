# PeopleBase frontend

React + TypeScript + Vite client for the current PeopleBase foundation modules: authentication, organization, employees, and account access management.

## Local Development

Follow the [repository guide](../README.md) for local Development and Full Docker
Production. Start PostgreSQL from the repository root with `docker compose up -d --wait`.
Run the backend locally with the `local` profile. From `frontend/`, copy
`.env.example` to `.env`, run `npm ci`, then `npm run dev` (PowerShell: `npm.cmd`).
Use Node 24/npm 11. Vite reads development ports from the root `.env`; browser
requests to `/api` are proxied to the local backend. Production uses Nginx.

## Commands

```bash
npm run dev
npm run build
npm run lint
npm test
npm run preview
```

## Module integration

Use the current UI-ID package in the local design workspace. Read its AGENTS.md,
ui-index.json, guide and fields alongside docs/design/DESIGN_SYSTEM.md. The
wireframe defines layout. Verify actions and data against the current controller,
DTO and business rules. Use the shared layout and components before adding new ones.

- Register navigation in src/routes/navigation.ts. Sidebar, route guards and
  post-login destinations must agree. A UI-ID alone never enables a page.
- Match permission and scope on the same effective grant and check navigation
  eligibility from the current account. The API enforces operations and targets.
- Use src/api/client.ts with API-relative paths. Keep anonymous authentication
  requests anonymous. Revalidate the session after account or grant changes.
- For isolated integration use a dedicated database and configure the API target
  before starting either service. Never point a test migration at a shared database.
  Set VITE_API_BASE_URL to / for the proxy or an explicit API origin allowed by CORS.
  Only public values belong in VITE_ variables.

## UI-02 Dashboard

Use the UI-02_Dashboard package and src/dashboard/widgetCatalog.json. The
selector needs authorized query results. Missing data must not become zero.

An integration must supply current backend-authorized results scoped to the session, with an independently authorized destination and operation. Each widget destination has its own reviewed permission and implemented route. Use the same result key for identical queries or actions in the same resolved scope. Supply separate results for separately authorized destinations. Discard results when the session, effective grants, scope or business eligibility changes. The frontend selector only composes the verified results and applies the presentation limits.
