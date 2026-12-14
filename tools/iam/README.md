# PeopleBase approved-default rollout

This tool prepares and applies only the approved subset in `approved-template.v1.json`. The complete proposal is `default-permission-matrix.v1.json`: PROPOSED, UNRESOLVED and NOT_GRANTED cells are never executable instructions. NOT_GRANTED does not revoke a legitimate existing grant.

No database driver or SQL writer is used. The tool calls the existing authenticated Role and Management Level APIs. Backend remains the authorization authority. Default source templates never assign a Role to an Account, mutate Employee/Assignment/catalog/migrations, activate an inactive Role, or remove a non-template Permission.

IAM-02 updates the executable template to `IAM-02/approved-defaults-v2`: **39 approved cells** (12 Management Level links, HR_SPECIALIST 9, HR_MANAGER 18). The JSON filenames and schemaVersion remain v1; policy version, template ID and content hash change. The matrix also retains 27 PROPOSED and 76 UNRESOLVED cells, which are not executable. Protected Employee rights are excluded from HR defaults; existing legitimate delegation remains untouched. CB_SPECIALIST and FINANCE are not created.

IAM-02 has applied the Owner-approved live plan to Native Development `localhost:5432/peoplebase`, schema public, through `http://localhost:8080`: V12/59 active permissions, 12 Level links, HR_SPECIALIST9 and HR_MANAGER18 at ORGANIZATION (27 RolePermission links). Three committed API operations added 29 links; a fresh live dry-run is a no-op. No Account/Employee/Assignment/RoleGrant was created or assigned. Receipt: `.tmp/iam02/development-apply-receipt.json`; actual rollout and approval are recorded in `docs/reports/IAM-02_DEVELOPMENT_PERMISSION_ROLLOUT_REPORT.md`. Production was not changed. This target-specific approval does not authorize another target or a changed live plan. Offline diffs remain review-only and cannot be applied.

IAM-01 plans/receipts are bound to the prior template ID/hash and cannot be used with IAM-02. Preserve the prior tool/template artifacts if restoring an earlier operational rollout; never rewrite a historical receipt. The engine retains its `IAM-01 apply/rollback` audit marker as tool provenance; include IAM-02 and the approved target/plan reference in the operator reason.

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
node --test tools/iam/rollout.test.mjs
```

The focused PostgreSQL fixture test is guarded by `iam01.pg` and a private database prefix; do not run it on an existing development database. Accepted IAM-01 CLI/API/Browser evidence is retained in `.tmp/iam01/`. IAM-02 rollout evidence is in `.tmp/iam02/`; IAM-03 acceptance evidence is in `.tmp/iam03/`. See `docs/reports/IAM-02_DEVELOPMENT_PERMISSION_ROLLOUT_REPORT.md` and `docs/reports/IAM-03_ACCESS_MANAGEMENT_ACCEPTANCE_REPORT.md`. Do not rerun the old IAM-01 scripts expecting its earlier 21-cell policy against the updated template.
