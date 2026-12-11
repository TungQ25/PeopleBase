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

## Access by backend role

- `ADMIN`: dashboard, employee management, departments, positions, accounts, and unlinked-admin profile handling.
- `HR`: dashboard, employee management, departments, positions, and own profile.
- `MANAGER` / `EMPLOYEE`: dashboard, read-only organization pages, and own profile.

The frontend uses the backend as the permission authority. JWT sessions are kept in `localStorage` for this development client. The app revalidates the current account on startup and refreshes its grants on focus and periodically. A rejected request can only clear the session that sent its token. Public sign-in, activation, and password reset calls are anonymous.

## UI-02 Dashboard

`/dashboard` uses the shared application layout. The nine Hybrid RBAC wireframes guide the welcome area, three-column summary and two panels. The base frame supplies the content width and spacing. The UI uses the frontend tokens and styles from `src/index.css` and `src/App.css`.

The workspace design reference is in `docs/design/DESIGN_SYSTEM.md`. The December 7 export's [master index](../docs/design/figma-export/99_Master_Index_p002_part-00005/master-index.json) lists UI-02 as its only active UI ID, with one base frame and nine Hybrid RBAC references. Its ten entries match the same export job's `UI-02_Dashboard` package. Each screen index points to `preview.png`, `spec.md`, and a `structure.json` with the native frame reference in `full/units`.

`src/dashboard/widgetCatalog.json` contains the UI fields from `dashboard-widgets.v1.1.json`, joined to `dashboard-visibility.v1.1.json` by widget ID. All 105 bindings are on hold. The current session API provides legacy role information, and the approved permission, eligibility, destination and data-query contracts for these widgets are pending. The Dashboard shows a welcome and an empty overview until authorized results are available.

An integration must supply current backend-authorized results scoped to the session, with an independently authorized destination and operation. Each widget destination has its own reviewed permission and implemented route. Use the same result key for identical queries or actions in the same resolved scope. Supply separate results for separately authorized destinations. Discard results when the session, effective grants, scope or business eligibility changes. The frontend selector only composes the verified results and applies the presentation limits.

Run the dashboard, permission and session tests with `node --test tests/dashboard.test.mjs tests/permissions.test.mjs tests/session.test.mjs` on Node 24.

## Employee and account lifecycle

An employee profile can exist without an account. New profiles default to `PENDING_ONBOARDING` with system access off. HR and ADMIN can select `PENDING_ONBOARDING`, `ACTIVE`, `INACTIVE`, or `RESIGNED` and choose whether an account is needed. Company email is optional for the profile. Provisioning requires a valid full-email username of at most 100 characters; missing email or a provisioning failure produces a warning while retaining the saved profile. Editing an employee with an existing account keeps its username and password.

Eligible employees receive one account with the default `EMPLOYEE` role. Create, edit, and status updates show credentials only when a new account was provisioned. A provisioning warning means the employee profile was saved; HR can provide the employee ID shown on the profile to an administrator, who can retry from Accounts. Existing accounts are retained, and administrators cannot change their own role.

`RESIGNED` disables an existing account. `INACTIVE` keeps the account's current status. Changing a position or reporting line does not assign a system role.
