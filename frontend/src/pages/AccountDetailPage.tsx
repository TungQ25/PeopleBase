import { useEffect, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { accountApi, accessApi } from "../api/peoplebase";
import { ApiRequestError, errorMessage } from "../api/client";
import { Alert, LoadingState, PageHeader, StatusBadge } from "../components/Common";
import { AccountLifecycleDialog } from "../components/AccountLifecycleDialog";
import { ManageAccountRolesDialog } from "../components/ManageAccountRolesDialog";
import { ResendActivationDialog } from "../components/ResendActivationDialog";
import { AdminResetPasswordDialog } from "../components/AdminResetPasswordDialog";
import { accountOperations } from "../utils/accountLifecycle";
import type { Account, AccountDetail, AccountLifecycleAction, RoleGrant } from "../types";
import { useAuth } from "../context/AuthContext";
import { formatDateTime, titleCase } from "../utils/format";
import "./AccountDetailPage.css";

export function AccountDetailPage() {
  const { id = "" } = useParams();
  const { account: actor, can } = useAuth();
  const [operation, setOperation] = useState<{ account: Account; action: AccountLifecycleAction }>();
  const [notice, setNotice] = useState("");
  const [rolesAccount, setRolesAccount] = useState<Account>();
  const [activation, setActivation] = useState<Account>();
  const [resetAccount, setResetAccount] = useState<Account>();
  const accountId = Number(id);
  const validId = /^[1-9]\d*$/.test(id) && Number.isSafeInteger(accountId);
  const [revision, setRevision] = useState(0);
  const key = JSON.stringify([id, revision, actor?.accountId, actor?.grants]);
  const [result, setResult] = useState<{ key: string; detail?: AccountDetail; error?: string; status?: number }>();
  const [grantResult, setGrantResult] = useState<{ key: string; grants?: RoleGrant[]; error?: string }>();

  useEffect(() => {
    if (!validId) return;
    let active = true;
    accountApi.detail(accountId)
      .then((detail) => { if (active) setResult({ key, detail }); })
      .catch((failure: unknown) => {
        if (active) setResult({ key, error: errorMessage(failure), status: failure instanceof ApiRequestError ? failure.status : undefined });
      });
    return () => { active = false; };
  }, [accountId, validId, key]);

  const current = result?.key === key ? result : undefined;
  const detail = current?.detail;
  const account = detail?.account;
  const employee = detail?.employee;
  const missing = !validId || current?.status === 404;
  const forbidden = current?.status === 403;
  const currentGrants = grantResult?.key === key ? grantResult : undefined;

  useEffect(() => {
    if (!account || account.employeeId === null) return;
    let active = true;
    accessApi.grants(account.accountId)
      .then((grants) => { if (active) setGrantResult({ key, grants }); })
      .catch((failure: unknown) => { if (active) setGrantResult({ key, error: errorMessage(failure) }); });
    return () => { active = false; };
  }, [account, key]);

  return <div className="page account-detail-page">
    <p className="page-description">Accounts / Account Detail</p>
    <PageHeader title="Account Detail" description="Review account identity and access information."
      action={<Link className="button button-secondary" to="/accounts">Back to Accounts</Link>} />
    {notice && <Alert type="success">{notice}</Alert>}
    {missing ? <Alert>Account not found.</Alert> : forbidden ? <Alert>You do not have permission to view this account.</Alert>
      : current?.error ? <div><Alert>{current.error}</Alert><button className="button button-secondary" onClick={() => setRevision((value) => value + 1)}>Retry</button></div>
      : !account ? <LoadingState label="Loading account…" /> : <>
        <section className="panel detail-section account-detail-identity">
          <div className="account-detail-heading"><div><h2>{account.fullName || account.username}</h2><p>{account.username}{account.employeeCode && ` · ${account.employeeCode}`}</p></div><StatusBadge value={account.status} /></div>
          <div className="row-actions" aria-label="Account actions">{accountOperations.filter(({ action, permission }) => action !== "REVOKE_SESSIONS" && account.lifecycleActions.includes(action) && can(permission))
              .map(({ action, label }) => <button key={action} className="button button-small" onClick={() => { setNotice(""); setOperation({ account, action }); }}>{label}</button>)}
              {account.employeeId !== null && <button className="button button-small" onClick={() => setRolesAccount(account)}>Manage roles</button>}
              {account.canResendActivation && can("account.resend_activation") && <button className="button button-small" onClick={() => setActivation(account)}>Resend activation</button>}
              {account.canResetPassword && can("account.reset_password") && <button className="button button-small" onClick={() => setResetAccount(account)}>Admin reset password</button>}
          </div>
        </section>
        <div className="detail-grid">
          <section className="panel detail-section">
            <h2>Account Information</h2>
            <dl className="details-list">
              <div><dt>Account ID</dt><dd>{account.accountId}</dd></div>
              <div><dt>Username</dt><dd>{account.username}</dd></div>
              <div><dt>Account Type</dt><dd>{titleCase(account.accountType)}</dd></div>
              <div><dt>Account Status</dt><dd><StatusBadge value={account.status} /></dd></div>
              <div className="detail-wide"><dt>Last Login</dt><dd>{account.lastLoginAt ? formatDateTime(account.lastLoginAt) : "—"}</dd></div>
            </dl>
          </section>
          <section className="panel detail-section">
            <h2>Linked Employee</h2>
            {!employee ? <p>No linked employee.</p> : <dl className="details-list">
              <div><dt>Employee Code</dt><dd>{detail?.canViewEmployee ? <Link to={`/employees/${employee.employeeId}`}>{employee.employeeCode}</Link> : employee.employeeCode}</dd></div>
              <div><dt>Employee Name</dt><dd>{employee.fullName}</dd></div>
              <div><dt>Employee Status</dt><dd><StatusBadge value={employee.employeeStatus} /></dd></div>
              <div><dt>Work Email</dt><dd>{employee.workEmail}</dd></div>
              <div><dt>Department</dt><dd>{employee.department?.name ?? "—"}</dd></div>
              <div><dt>Management Level</dt><dd>{employee.managementLevel ? titleCase(employee.managementLevel) : "—"}</dd></div>
            </dl>}
          </section>
        </div>
        <section className="panel detail-section account-detail-roles">
          <h2>Supplementary Role Grants</h2>
          <p>{account.roles.length ? account.roles.join(", ") : "No current supplementary roles."}</p>
          {account.employeeId === null ? <p>No supplementary role grants.</p>
            : !currentGrants ? <LoadingState label="Loading role grants…" />
            : currentGrants.error ? <><Alert>{currentGrants.error}</Alert><button className="button button-secondary" onClick={() => setRevision((value) => value + 1)}>Retry role grants</button></>
            : !currentGrants.grants?.length ? <p>No supplementary role grants.</p>
            : <div className="table-wrap"><table className="employee-table">
              <thead><tr><th>Role</th><th>Default Scope</th><th>Valid From</th><th>Valid To</th><th>Grant History</th></tr></thead>
              <tbody>{currentGrants.grants.map((grant) => <tr key={grant.id}>
                <td>{grant.role}{!grant.roleActive && " (inactive)"}</td><td>{titleCase(grant.scope)}</td><td>{formatDateTime(grant.effectiveFrom)}</td>
                <td>{grant.effectiveTo ? formatDateTime(grant.effectiveTo) : "Open-ended"}</td><td>{grant.reason}<small className="table-secondary">Granted by {grant.grantedBy}{grant.revokedBy && ` · Revoked by ${grant.revokedBy}`}</small></td>
              </tr>)}</tbody>
            </table></div>}
        </section>
        <section className="panel detail-section account-detail-permissions">
          <h2>Effective Permissions</h2>
          {detail?.effectivePermissions === null ? <p>You do not have permission to view effective permissions.</p>
            : !detail?.effectivePermissions.length ? <p>No effective permissions.</p>
            : <div className="table-wrap"><table className="employee-table">
              <thead><tr><th>Permission</th><th>Scope</th><th>Source</th></tr></thead>
              <tbody>{detail.effectivePermissions.map((grant, index) => <tr key={`${grant.permission}:${grant.scope}:${grant.source}:${index}`}>
                <td>{grant.permission}</td><td>{titleCase(grant.scope)}</td><td>{grant.source}</td>
              </tr>)}</tbody>
            </table></div>}
        </section>
      </>}
    {operation && <AccountLifecycleDialog account={operation.account} action={operation.action} onClose={() => setOperation(undefined)}
      onInvalidate={() => setRevision(value => value + 1)} onSuccess={message => { setOperation(undefined); setNotice(message); setRevision(value => value + 1); }} />}
    {rolesAccount && <ManageAccountRolesDialog account={rolesAccount} onClose={() => setRolesAccount(undefined)} onChanged={() => setRevision(value => value + 1)} />}
    {activation && <ResendActivationDialog account={activation} onClose={() => setActivation(undefined)} onChanged={() => setRevision(value => value + 1)} />}
    {resetAccount && <AdminResetPasswordDialog account={resetAccount} onClose={() => setResetAccount(undefined)} onChanged={() => setRevision(value => value + 1)} />}
  </div>;
}
