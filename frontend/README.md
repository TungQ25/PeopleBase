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
npm run preview
```

## Access under Hybrid RBAC V1.1

- `SYSTEM_OWNER` and `MEMBER` are account types. Mandatory business rules still apply to the owner. A member's effective grants come from their current Management Level and zero or more supplementary Roles. CEO is a Management Level.
- The [Sidebar](src/routes/navigation.ts) and [route guards](src/routes/Guards.tsx) use the session's effective grants and applicable eligibility flags. For each required permission, the [scope check](src/routes/permissions.ts) must match the same grant. Opening a page does not authorize every action on it.
- The backend checks each request against the target, effective dates, applicable management relationships and protected employee rules. Role names alone do not determine access.

The frontend uses the backend as the permission authority. JWT sessions are kept in `localStorage` for this development client. The app revalidates the current account on startup and refreshes its grants on focus and periodically. A rejected request can only clear the session that sent its token. Public sign-in, activation, and password reset calls are anonymous.

## UI-02 Dashboard

`/dashboard` uses the shared application layout. The nine Hybrid RBAC wireframes guide the welcome area, three-column summary and two panels. The UI uses the frontend tokens and styles from `src/index.css` and `src/App.css`.

Use the [Design System](../docs/design/DESIGN_SYSTEM.md) for shared styles and the [UI-02 guide](../docs/design/figma-export/UI-02_Dashboard/AGENT_DASHBOARD_GUIDE.md) and [fields](../docs/design/figma-export/UI-02_Dashboard/dashboard-fields.v1.1.json) for design references. The [UI-02 index](../docs/design/figma-export/UI-02_Dashboard/ui-index.json) locates the frames in this package.

The [frontend catalog](src/dashboard/widgetCatalog.json) holds widget IDs, kinds, labels and display limits. The [selector](src/dashboard/widgets.ts) uses widget IDs to resolve bindings. A design label or node can refer to both a summary and a shortcut. Keep their IDs distinct. All 105 bindings are currently null, so the Dashboard shows a welcome and an empty overview. Display limits apply only to the preview and leave the authorized source queues intact.

An integration must supply current backend-authorized results scoped to the session, with an independently authorized destination and operation. Each widget destination has its own reviewed permission and implemented route. Use the same result key for identical queries or actions in the same resolved scope. Supply separate results for separately authorized destinations. Discard results when the session, effective grants, scope or business eligibility changes. The frontend selector only composes the verified results and applies the presentation limits.

Run the dashboard, permission and session tests with `node --test tests/dashboard.test.mjs tests/permissions.test.mjs tests/session.test.mjs` on Node 24.

## Employee and account lifecycle

New profiles start in `PENDING_ONBOARDING`. The backend assigns the company email at creation. The selected Employee Type determines whether creation also provisions an account. Automatic provisioning requires `account.provision` for the target in addition to employee creation access.

An employee can have a profile without an account. [Employee details](src/pages/EmployeeDetailPage.tsx) offers manual provisioning or activation email resend when the backend allows that action and the actor has the corresponding permission.

A newly provisioned account is a `MEMBER` in `PENDING_ACTIVATION` and uses the company email as its username. Activation is by email. If delivery fails, the account remains pending. Provisioning assigns no supplementary Role. `EMPLOYEE` is a Management Level.
