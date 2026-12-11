# IAM-01 approved-default rollout

This tool prepares and applies only the approved subset in `approved-template.v1.json`. The complete proposal is `default-permission-matrix.v1.json`: PROPOSED, UNRESOLVED and NOT_GRANTED cells are never executable instructions. NOT_GRANTED does not revoke a legitimate existing grant.

No database driver or SQL writer is used. The tool calls the existing authenticated Role and Management Level APIs. Backend remains the authorization authority. Default source templates never assign a Role to an Account, mutate Employee/Assignment/catalog/migrations, activate an inactive Role, or remove a non-template Permission.

IAM-01 has **not** applied this to development or production. Obtain Owner approval for the target and reviewed plan before an operational apply. The current development snapshot was read-only, V11/58 permissions, no Roles/Employees/RoleGrants; V12 deployment and missing defaults are separate from approval of new default rights.

## Plan

Use Node24 already used by this repository. No package installation is required. Put the token in the named environment variable through your local secure workflow; never put it in a command line, committed file or plan. `--url` accepts an API origin without userinfo/path/query. Outputs contain policy/version metadata, not bearer tokens or employee/account identities.

```powershell
node tools/iam/rollout.mjs dry-run --url http://127.0.0.1:18082 --token-env PEOPLEBASE_IAM_TOKEN --out .tmp/iam-plan.json
```

Review the JSON diff, conflicts, catalog notes, target origin and `planHash`. Keep outputs in ignored storage. Existing Roles retain name/description/active/scope and extra Permission links. An absent approved HR Role is created with its code as name, approved ORGANIZATION scope and standard active creation default, without any Account grant. Existing inactive Roles or mismatched scopes block the whole apply. Existing Level scope differences and mandatory baseline drift also block; mandatory links are verified, not recreated as optional links.

An offline development SQL snapshot can be converted to a review-only diff. Its input schema is the sanitized read-only snapshot used by IAM-01, with catalog, roles and levelLinks. Offline plans have no API revision and **cannot** be applied:

```powershell
node tools/iam/rollout.mjs dry-run --development-snapshot .tmp/iam01/development-snapshot.json --out .tmp/iam-development-review.json
```

## Apply

Apply requires a live reviewed plan, a nonblank reason and output receipt. This is a write command; it was executed only on the isolated IAM-01 test fixture during this task.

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
node --test tools/iam/rollout.test.mjs
```

The focused PostgreSQL fixture test is guarded by `iam01.pg` and a private database prefix; do not run it on an existing development database. Real CLI/API/Browser evidence and scope preservation are in `.tmp/iam01/`; the one task report is `docs/reports/IAM-01_DEFAULT_PERMISSION_MATRIX_REPORT.md`.
