# PeopleBase approved-default rollout

## Personnel Lifecycle on Development (LIFE-06, opt-in)

On 21 December 2026 Development moved from 41 to 92 bindings through the V59 IAM API. The Owner approved the 51 source/permission/scope tuples in `life06-defaults.mjs`. Profile `LIFE-06/approved-defaults-v4` adds 8 EMPLOYEE, 11 TEAM_MANAGER, 11 DEPARTMENT_MANAGER, 4 CEO, 8 HR_SPECIALIST and 9 HR_MANAGER links. The result is 46 level links and 46 role links. Startup, Flyway and individual assignments stay unchanged. See `docs/reports/IAM_PERSONNEL_LIFECYCLE_PERMISSION_ROLLOUT_REPORT.md` in the local documentation.

Use `--life06` explicitly for **each** command, including rollback review. Omitting it selects ORG-02. Later examples describe the generic ORG-02 engine. For a read-only review with a SYSTEM_OWNER session and a fresh output path, run the following command.

```powershell
node tools/iam/rollout.mjs dry-run --life06 --url http://127.0.0.1:8080 --out .tmp/iam-life06-review.json
```

Expect zero operations on the configured Development target. A new write needs its own approval. Before any initial apply, verify release and DB identity, empty Account Role history, 214 active permissions, four seeded roles, exact 41 baseline tuples, configuration audit and a protected backup. Only a fresh LIVE_API plan with six operations, exactly 51 additions and no conflicts qualifies. Offline snapshots cannot establish revocation history. The live profile blocks pending changes if either configuration audit has entries, even after rollback. Review that history with the Owner before any further grant.

Use separate protected files for each plan and receipt. Each PUT commits separately. On failure, reconcile the batch with both audit endpoints and the original receipt. Only confirmed deltas with matching post-write revisions qualify for rollback. A concurrent edit, unknown outcome or a different actor requires review. Never replay a partial batch to recover revoked access.

## Default CLI profile (ORG-02)

The executable template is now `ORG-02/approved-defaults-v3`: 41 approved links, HR_SPECIALIST/9 and HR_MANAGER/20. Only `team.create` and `team.update` were added to HR_MANAGER/ORGANIZATION; existing approved defaults remain intact. CB_SPECIALIST/FINANCE stay inactive without permissions. Team read uses `organization.view`; deactivation uses the corresponding update capability.

`V53__team_management_permissions.sql` inserts missing Team codes without modifying existing codes/activation. Only proven unused, pristine BASE-initialized policy receives default links: no Accounts/RoleGrants/audit history, exact seeded Role metadata and link history. Existing/customized/revoked runtime Role policy is preserved. No startup reconciler restores permissions.

After catalog integration, an unchanged existing approved39 runtime has an expected reviewed IAM delta of two HR_MANAGER links. Inspect customized/revoked configurations explicitly; never apply a plan just to force defaults. Extra legitimate permissions and metadata remain preserved. Changed template hashes invalidate old plans/receipts; keep historical receipts with their original template version.

The source keeps V20 for Schedule Generation and V32–V34 for Attendance, Leave and Overtime. For new databases, V1–V51 follow develop. V52__default_authorization_policy.sql initializes the 39 approved links before V53 adds the two Team links. V54–V57 add settings, leadership and personnel change permissions. Do not start this baseline against an Account Management database already using V35–V37.3 for these scripts. Preserve that database until its upgrade plan is approved.

Check Flyway history before upgrading an existing database. Earlier environments recorded Default Policy at V20 or V32, and the Organization fixture used V33 for Team. Those versions now identify different migrations. Such databases need a separate upgrade plan before startup. Do not edit applied history or checksums. The earlier V1–V33 fixture results do not cover the V1–V36 sequence.

## Historical default initialization (BASE-01)

BASE-01 accepted `V20__default_authorization_policy.sql` as one-time initialization of approved39. BASE-02 records its Docker acceptance; applied history is preserved. The paragraphs below describe historical BASE-01 behavior, while the ORG-02 section above defines the current executable defaults and initialization metadata.

The separate [Role initialization manifest](default-role-initialization.v1.json) describes four default identities: HR_SPECIALIST (active/ORGANIZATION/9), HR_MANAGER (active/ORGANIZATION/18), CB_SPECIALIST and FINANCE (inactive/ORGANIZATION/0). The two inactive future-module Roles have provisional scope only, with no approved business grants. They are not added to the executable grant template. The classified matrix retains its 39 APPROVED, 27 PROPOSED and 76 UNRESOLVED cells; this manifest does not approve future-module cells.

V20 validates catalog/Level/Role prerequisites and existing history before policy mutation, and runs atomically in PostgreSQL. Only a proven untouched V3 policy without prior Role use receives the 29 new links. Complete approved39 configurations retain metadata, custom Roles, extra permissions and legitimate delegation; only absent conflict-free inactive identities are added. Missing/partial/revoked/conflicting policy fails closed for controlled IAM reconciliation. No startup seeder restores permissions on restart. Flyway history and `FLYWAY_BASE_01` provenance on new rows record initialization without a fabricated business actor or audit event.

The tool remains responsible for controlled reconciliation: dry-run, reviewed apply, audit and delta rollback. It inspects only HR grant defaults, tolerates inactive CB_SPECIALIST/FINANCE, never activates or grants them, accepts catalogs larger than59, and produces a no-op for approved39 on a seeded database. UI-35/36 configure runtime policy; UI-34 manages Account Role Grants; AuthorizationService resolves effective access.

Do not use a rollout plan to undo a Flyway migration. IAM rollback restores only its own proven API deltas; it cannot remove seeded identities or migration history. Never delete Flyway rows, alter checksums, or assume empty Role identities can be physically removed. Existing operational approvals below remain target/plan-specific and historical; a new deployment/reconciliation needs its own target preflight and authorization.

The default profile prepares and applies only the approved subset in `approved-template.v1.json`. The proposal in `default-permission-matrix.v1.json` also records PROPOSED, UNRESOLVED and NOT_GRANTED cells. These statuses never authorize a write. LIFE-06 adds its separately approved entries in memory only.

No database driver or SQL writer is used. The tool calls the existing authenticated Role and Management Level APIs. Backend remains the authorization authority. Default source templates never assign a Role to an Account, mutate Employee/Assignment/catalog/migrations, activate an inactive Role, or remove a non-template Permission.

IAM-02 updates the executable template to `IAM-02/approved-defaults-v2`: **39 approved cells** (12 Management Level links, HR_SPECIALIST 9, HR_MANAGER 18). The JSON filenames and schemaVersion remain v1; policy version, template ID and content hash change. The matrix also retains 27 PROPOSED and 76 UNRESOLVED cells, which are not executable. Protected Employee rights are excluded from HR defaults; existing legitimate delegation remains untouched. The IAM Rollout Tool does not create CB_SPECIALIST or FINANCE; BASE-01 Flyway initialization owns those inactive identities.

IAM-02 has applied the Owner-approved live plan to Native Development `localhost:5432/peoplebase`, schema public, through `http://localhost:8080`: V12/59 active permissions, 12 Level links, HR_SPECIALIST9 and HR_MANAGER18 at ORGANIZATION (27 RolePermission links). Three committed API operations added 29 links; a fresh live dry-run is a no-op. No Account/Employee/Assignment/RoleGrant was created or assigned. Receipt: `.tmp/iam02/development-apply-receipt.json`; actual rollout and approval are recorded in `docs/reports/IAM-02_DEVELOPMENT_PERMISSION_ROLLOUT_REPORT.md`. Production was not changed. This target-specific approval does not authorize another target or a changed live plan. Offline diffs remain review-only and cannot be applied.

IAM-01 plans/receipts are bound to the prior template ID/hash and cannot be used with IAM-02. Preserve the prior tool/template artifacts if restoring an earlier operational rollout; never rewrite a historical receipt. The engine retains its `IAM-01 apply/rollback` audit marker as tool provenance; include IAM-02 and the approved target/plan reference in the operator reason.

## Plan

Use Node 24. No package installation is required. Put the token in the named environment variable through your local secure workflow. Keep it out of command lines, committed files and plans. `--url` accepts an API origin without userinfo/path/query. Plans contain policy, version and actor ID metadata.

```powershell
node tools/iam/rollout.mjs dry-run --url http://127.0.0.1:18082 --token-env PEOPLEBASE_IAM_TOKEN --out .tmp/iam-plan.json
```

Review the JSON diff, conflicts, catalog notes, target origin and `planHash`. Keep outputs in ignored storage. Existing Roles retain name/description/active/scope and extra Permission links. An absent approved HR Role is created with its code as name, approved ORGANIZATION scope and standard active creation default, without any Account grant. Existing inactive Roles or mismatched scopes block the whole apply. Existing Level scope differences and mandatory baseline drift also block; mandatory links are verified, not recreated as optional links.

An offline development SQL snapshot can be converted to a review-only diff. Its input schema is the sanitized read-only snapshot used by IAM-01, with catalog, roles and levelLinks. Offline plans have no API revision and **cannot** be applied:

```powershell
node tools/iam/rollout.mjs dry-run --development-snapshot .tmp/iam01/development-snapshot.json --out .tmp/iam-development-review.json
```

## Apply

Apply requires a live reviewed plan, a nonblank reason and output receipt. This is a write command. The approved Native Development rollout above is complete; the example below targets a test fixture and does not authorize another operational apply.

```powershell
node tools/iam/rollout.mjs apply --url http://127.0.0.1:18082 --plan .tmp/iam-plan.json --reason "Owner-approved target rollout" --out .tmp/iam-receipt.json
```

The tool validates the bundled approved template against the classified matrix, rebuilds the reviewed plan from its pinned snapshot, preflights all current conflicts/revisions and Backend write affordances, and submits existing versioned commands. Each API command retains its existing DB transaction and audit. There is no cross-request database transaction. Role configuration still uses `role.configure/ORGANIZATION` and per-Permission delegation/no-own-source guards; Level configuration uses `management_level.configure/ORGANIZATION` and its own guards. Role read alone does not authorize either operation.

The required codes must exist and be active. Missing unrelated V12 catalog items are reported as notes; the tool cannot create or migrate the catalog. Fix catalog/deployment and scope/inactive/mandatory conflicts through separately authorized work, then generate a fresh plan. Never edit a plan to bypass a conflict.

Replaying a reviewed plan after successful application is a no-op if approved defaults are satisfied. New custom permissions remain untouched. A fresh dry-run shows no operations. Replays add no policy audit events.

Receipts are written before each request and updated after the API response and verified post-state/revision. If a later request fails, committed entries remain documented. A known 4xx rejection is not reported as a commit; network/5xx outcomes are uncertain. `PENDING`, `OUTCOME_UNKNOWN` or `COMMITTED_UNVERIFIED` entries require reconciliation against server audit and current state; automatic rollback refuses uncertain receipts. Do not assume a timeout means no commit or blindly replay a write. New dry-run/read operations are safe for inspection.

## Audited restoration

Review rollback independently. It restores only proven committed deltas and preflights current revisions; changes made after rollout block rollback. All restoration commands have a new required reason/batch marker in the same existing audit system.

```powershell
node tools/iam/rollout.mjs rollback-dry-run --url http://127.0.0.1:18082 --receipt .tmp/iam-receipt.json --out .tmp/iam-rollback-plan.json
node tools/iam/rollout.mjs rollback --url http://127.0.0.1:18082 --receipt .tmp/iam-receipt.json --plan .tmp/iam-rollback-plan.json --reason "Owner-approved configuration restoration" --out .tmp/iam-rollback-receipt.json
```

Existing Role permissions and metadata return to the pre-rollout policy; only optional Level links added by this rollout are removed. Mandatory SELF is never removed. A newly created Role cannot return to physical absence because the accepted API has no delete contract: it stays active with an empty Permission set and retained identity/audit/history. The rollback plan explicitly lists `residualCreatedRole`. It does not delete RoleGrant records, reactivate/deactivate Roles or restore expired/revoked grants. Configuration rollback changes effective rights of current grants according to the live resolver, so review its impact; it is not a data/session/time-machine restore.

If another actor edits policy after rollout, preserve that work, inspect the diff/audit and prepare an explicitly authorized reconciliation. Do not rewrite the receipt's revisions or force overwrite. Policy changes keep the accepted live authorization/JWT semantics; Account Grant/Revoke continues to use its separate session invalidation contract.

## Verification

```powershell
node --test "tools/iam/*.test.mjs"
```

The focused PostgreSQL fixture test is guarded by `iam01.pg` and a private database prefix; do not run it on an existing development database. Accepted IAM-01 CLI/API/Browser evidence is retained in `.tmp/iam01/`. IAM-02 rollout evidence is in `.tmp/iam02/`; IAM-03 acceptance evidence is in `.tmp/iam03/`. See `docs/reports/IAM-02_DEVELOPMENT_PERMISSION_ROLLOUT_REPORT.md` and `docs/reports/IAM-03_ACCESS_MANAGEMENT_ACCEPTANCE_REPORT.md`. Do not rerun the old IAM-01 scripts expecting its earlier 21-cell policy against the updated template.
