import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { accountApi } from "../api/peoplebase";
import { ApiRequestError, errorMessage } from "../api/client";
import { Alert, EmptyState, LoadingState, PageHeader, StatusBadge } from "../components/Common";
import { useAuth } from "../context/AuthContext";
import { ManageAccountRolesDialog } from "../components/ManageAccountRolesDialog";
import { ResendActivationDialog } from "../components/ResendActivationDialog";
import { AdminResetPasswordDialog } from "../components/AdminResetPasswordDialog";
import { AccountLifecycleDialog } from "../components/AccountLifecycleDialog";
import { accountOperations } from "../utils/accountLifecycle";
import type { Account, AccountDirectory, AccountDirectoryQuery, AccountLifecycleAction } from "../types";
import { titleCase } from "../utils/format";
import "./AccountsPage.css";

export function AccountsPage() {
  const { account: current, can } = useAuth();
  const [query, setQuery] = useState<AccountDirectoryQuery>({ page: 0, size: 20 });
  const [revision, setRevision] = useState(0);
  const key = JSON.stringify([query, revision, current?.accountId, current?.grants]);
  const [result, setResult] = useState<{ key: string; data?: AccountDirectory; error?: string; status?: number }>();
  const directory = result?.key === key ? result.data : undefined;
  const directoryError = result?.key === key ? result.error : undefined;
  const forbidden = result?.key === key && result.status === 403;
  const search = query.search ?? "";
  const [notice, setNotice] = useState("");
  const [operation, setOperation] = useState<{ account: Account; action: AccountLifecycleAction }>();
  const [selected, setSelected] = useState<Account>();
  const [activation, setActivation] = useState<Account>();
  const [resetAccount, setResetAccount] = useState<Account>();
  useEffect(() => {
    let active = true;
    const timer = window.setTimeout(() => {
      accountApi.directory(query).then((data) => {
        if (!active) return;
        if (query.page > 0 && data.items.length === 0) setQuery((previous) => ({ ...previous, page: Math.max(0, Math.ceil(data.total / data.size) - 1) }));
        else setResult({ key, data });
      })
        .catch((failure: unknown) => { if (active) setResult({ key, error: errorMessage(failure), status: failure instanceof ApiRequestError ? failure.status : undefined }); });
    }, 180);
    return () => { active = false; window.clearTimeout(timer); };
  }, [key, query]);

  function filter(values: Partial<AccountDirectoryQuery>) { setQuery((previous) => ({ ...previous, ...values, page: 0 })); }
  function reload() { setRevision((value) => value + 1); }

  const visible = directory?.items;
  const filtered = !!(search || query.accountType || query.status || query.managementLevel || query.role || query.departmentId);

  return (
    <div className="page accounts-page">
      <PageHeader title="Accounts" description="Review employee accounts and access." />
      {directory?.summary && <div className="account-summary" aria-label="Account summary">
        {([['Total Accounts', 'total'], ['Active', 'active'], ['Pending Activation', 'pendingActivation'], ['Locked', 'locked'], ['Disabled', 'disabled']] as const)
          .map(([label, field]) => <section className="panel" key={field}><span>{label}</span><strong>{directory.summary[field]}</strong></section>)}
      </div>}
      {notice && !selected && <Alert type="info">{notice}</Alert>}
      <section className="panel list-panel">
        <div className="account-directory-heading"><h2>Account Directory</h2></div>
        <div className="list-toolbar account-search">
          <label><span>Search</span><input aria-label="Search accounts" value={search} maxLength={200} onChange={(event) => filter({ search: event.target.value })} placeholder="Username, employee name or code" /></label>
          <button className="button button-secondary" disabled={!filtered} onClick={() => setQuery({ page: 0, size: query.size })}>Clear filters</button>
        </div>
        <div className="list-toolbar account-filters">
          <label><span>Account Type</span><select aria-label="Filter by account type" value={query.accountType ?? ""} onChange={(event) => filter({ accountType: event.target.value as AccountDirectoryQuery['accountType'] })}>
            <option value="">All account types</option><option value="SYSTEM_OWNER">System Owner</option><option value="MEMBER">Member</option>
          </select></label>
          <label><span>Status</span><select aria-label="Filter by account status" value={query.status ?? ""} onChange={(event) => filter({ status: event.target.value as AccountDirectoryQuery['status'] })}>
            <option value="">All statuses</option>{['ACTIVE', 'PENDING_ACTIVATION', 'LOCKED', 'DISABLED'].map((status) => <option key={status} value={status}>{titleCase(status)}</option>)}
          </select></label>
          <label><span>Management Level</span><select aria-label="Filter by management level" value={query.managementLevel ?? ""} onChange={(event) => filter({ managementLevel: event.target.value as AccountDirectoryQuery['managementLevel'] })}>
            <option value="">All management levels</option>{['EMPLOYEE', 'TEAM_MANAGER', 'DEPARTMENT_MANAGER', 'CEO'].map((level) => <option key={level} value={level}>{titleCase(level)}</option>)}
          </select></label>
          <label><span>Role</span><select aria-label="Filter by role" value={query.role ?? ""} onChange={(event) => filter({ role: event.target.value })}>
            <option value="">All roles</option>{query.role && !directory?.filters.roles.includes(query.role) && <option value={query.role}>{query.role}</option>}
            {directory?.filters.roles.map((role) => <option key={role}>{role}</option>)}
          </select></label>
          <label><span>Department</span><select aria-label="Filter by department" value={query.departmentId ?? ""} onChange={(event) => filter({ departmentId: event.target.value })}>
            <option value="">All departments</option>{query.departmentId && !directory?.filters.departments.some((department) => String(department.id) === query.departmentId) && <option value={query.departmentId}>Selected department</option>}
            {directory?.filters.departments.map((department) => <option key={department.id} value={department.id}>{department.name}</option>)}
          </select></label>
        </div>
        {directoryError ? <div className="account-directory-error"><Alert>{forbidden ? "You do not have permission to view accounts." : directoryError}</Alert><button className="button button-secondary" onClick={reload}>Retry</button></div>
          : !directory ? <LoadingState label="Loading accounts…" />
          : visible?.length === 0 ? <EmptyState title="No accounts found" description={filtered ? "Try changing your search or filters." : "There are no accounts available to view."} />
          : <div className="table-wrap"><table className="employee-table account-table">
          <thead><tr><th>Account / Employee</th><th>Type</th><th>Management Level</th><th>Roles</th><th>Status</th><th>Actions</th></tr></thead>
          <tbody>{visible?.map((item) => (
            <tr key={item.accountId}>
              <td><strong>{item.fullName || item.username}</strong>{item.fullName && <small className="table-secondary">{item.username}</small>}<small className="table-secondary">{item.employeeCode ?? "No linked employee"}</small></td><td>{titleCase(item.accountType)}</td>
              <td>{item.managementLevel ? titleCase(item.managementLevel) : "—"}</td><td>{item.roles.join(", ") || "—"}</td><td><StatusBadge value={item.status} /></td>
              <td><div className="row-actions">
                <Link className="button button-small" to={`/accounts/${item.accountId}`}>View</Link>
                {item.accountType === "MEMBER" &&
                  <button className="button button-small" onClick={() => setSelected(item)}>Manage roles</button>}
                {item.canResendActivation && can("account.resend_activation") && <button className="button button-small" onClick={() => setActivation(item)}>Resend activation</button>}
                {item.canResetPassword && can("account.reset_password") && <button className="button button-small" onClick={() => setResetAccount(item)}>Admin reset password</button>}
                {accountOperations.filter(({ action, permission }) => item.lifecycleActions.includes(action) && can(permission))
                  .map(({ action, label }) => <button key={action} className="button button-small"
                    onClick={() => { setNotice(""); setOperation({ account: item, action }); }}>{label}</button>)}
              </div></td>
            </tr>
          ))}</tbody>
        </table></div>}
        {directory && <div className="pagination account-pagination">
          <span aria-live="polite">{directory.total} account{directory.total === 1 ? "" : "s"} · Page {directory.page + 1} of {Math.max(1, Math.ceil(directory.total / directory.size))}</span>
          <label>Rows per page <select aria-label="Rows per page" value={query.size} onChange={(event) => filter({ size: Number(event.target.value) })}>{[10, 20, 50, 100].map((size) => <option key={size}>{size}</option>)}</select></label>
          <div className="row-actions"><button className="button button-small" disabled={query.page === 0} onClick={() => setQuery({ ...query, page: query.page - 1 })}>Previous</button>
            <button className="button button-small" disabled={(query.page + 1) * query.size >= directory.total} onClick={() => setQuery({ ...query, page: query.page + 1 })}>Next</button></div>
        </div>}
      </section>
      {operation && <AccountLifecycleDialog account={operation.account} action={operation.action} onClose={() => setOperation(undefined)} onInvalidate={reload}
        onSuccess={(message) => { setOperation(undefined); setNotice(message); reload(); }} />}
      {selected && <ManageAccountRolesDialog account={selected} onClose={() => setSelected(undefined)} onChanged={reload} />}
      {activation && <ResendActivationDialog account={activation} onClose={() => setActivation(undefined)} onChanged={reload} />}
      {resetAccount && <AdminResetPasswordDialog account={resetAccount} onClose={() => setResetAccount(undefined)} onChanged={reload} />}
    </div>
  );
}
