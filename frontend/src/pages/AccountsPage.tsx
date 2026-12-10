import { useEffect, useState } from "react";
import type { FormEvent } from "react";
import { Link } from "react-router-dom";
import { accountApi, accessApi } from "../api/peoplebase";
import { ApiRequestError, errorMessage } from "../api/client";
import { Alert, EmptyState, LoadingState, Modal, PageHeader, StatusBadge } from "../components/Common";
import { useAuth } from "../context/AuthContext";
import type { Account, AccountDirectory, AccountDirectoryQuery, AccountLifecycleAction, RoleGrant, RoleGrantOptions } from "../types";
import { formatDateTime, titleCase } from "../utils/format";
import "./AccountsPage.css";

const operations: { action: AccountLifecycleAction; permission: string; label: string }[] = [
  { action: "LOCK", permission: "account.lock", label: "Lock" },
  { action: "UNLOCK", permission: "account.unlock", label: "Unlock" },
  { action: "DISABLE", permission: "account.disable", label: "Disable" },
  { action: "REVOKE_SESSIONS", permission: "account.revoke_sessions", label: "Revoke sessions" },
];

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
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const [operation, setOperation] = useState<{ account: Account; action: AccountLifecycleAction }>();
  const [selected, setSelected] = useState<Account>();
  const [grants, setGrants] = useState<RoleGrant[]>([]);
  const [options, setOptions] = useState<RoleGrantOptions>();
  const [optionsError, setOptionsError] = useState("");
  const [effectiveFrom, setEffectiveFrom] = useState("");
  const [effectiveTo, setEffectiveTo] = useState("");
  const selectedId = selected?.accountId;
  const canAssignRole = can("role.assign") && selectedId !== current?.accountId;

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

  useEffect(() => {
    if (!selectedId || !canAssignRole) return;
    let active = true;
    const timer = window.setTimeout(() => {
      const from = effectiveFrom ? new Date(effectiveFrom).toISOString() : "";
      const to = effectiveTo ? new Date(effectiveTo).toISOString() : "";
      accessApi.grantOptions(selectedId, from, to)
        .then((result) => { if (active) { setOptions(result); setOptionsError(""); } })
        .catch((failure) => { if (active) setOptionsError(errorMessage(failure)); });
    }, 150);
    return () => { active = false; window.clearTimeout(timer); };
  }, [selectedId, canAssignRole, effectiveFrom, effectiveTo, grants]);

  async function perform(work: () => Promise<void>) {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await work();
    } catch (failure) {
      setError(errorMessage(failure));
    } finally {
      setBusy(false);
    }
  }

  function change(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!operation) return;
    const reason = String(new FormData(event.currentTarget).get("reason"));
    void perform(async () => {
      await accountApi.lifecycle(operation.account.accountId, operation.action, reason);
      reload();
      setOperation(undefined);
      setNotice("Account updated.");
    });
  }

  function openGrants(account: Account) {
    void perform(async () => {
      setGrants(await accessApi.grants(account.accountId));
      setOptions(undefined);
      setOptionsError("");
      setEffectiveFrom("");
      setEffectiveTo("");
      setSelected(account);
    });
  }

  function grant(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!selected) return;
    const form = new FormData(event.currentTarget);
    void perform(async () => {
      await accessApi.grant(selected.accountId, {
        roleId: Number(form.get("role")),
        reason: String(form.get("reason")),
        effectiveFrom: effectiveFrom ? new Date(effectiveFrom).toISOString() : undefined,
        effectiveTo: effectiveTo ? new Date(effectiveTo).toISOString() : undefined,
      });
      setOptions((currentOptions) => currentOptions && { ...currentOptions, roles: [] });
      setGrants(await accessApi.grants(selected.accountId));
      reload();
      setNotice(effectiveFrom ? "Role grant scheduled." : "Role granted.");
    });
  }

  function revoke(grant: RoleGrant) {
    if (!selected) return;
    const reason = window.prompt("Reason for revoking this grant");
    if (!reason?.trim()) return;
    void perform(async () => {
      await accessApi.revoke(selected.accountId, grant.id, reason);
      setOptions((currentOptions) => currentOptions && {
        ...currentOptions, revocableGrantIds: currentOptions.revocableGrantIds.filter((id) => id !== grant.id),
      });
      setGrants(await accessApi.grants(selected.accountId));
      reload();
    });
  }

  const visible = directory?.items;
  const filtered = !!(search || query.accountType || query.status || query.managementLevel || query.role || query.departmentId);

  return (
    <div className="page accounts-page">
      <PageHeader title="Accounts" description="Review employee accounts and access." />
      {directory?.summary && <div className="account-summary" aria-label="Account summary">
        {([['Total Accounts', 'total'], ['Active', 'active'], ['Pending Activation', 'pendingActivation'], ['Locked', 'locked'], ['Disabled', 'disabled']] as const)
          .map(([label, field]) => <section className="panel" key={field}><span>{label}</span><strong>{directory.summary[field]}</strong></section>)}
      </div>}
      {error && !selected && !operation && <Alert>{error}</Alert>}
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
                  <button className="button button-small" disabled={busy} onClick={() => openGrants(item)}>Role grants</button>}
                {item.canResendActivation && can("account.resend_activation") &&
                  <button className="button button-small" disabled={busy} onClick={() => void perform(async () => {
                    const result = await accountApi.resend(item.accountId);
                    setNotice(result.delivery === "SENT" ? "Activation email sent."
                      : result.delivery === "UNSENT" ? "Email could not be sent. You can try again."
                      : "A link is already available or this account is no longer pending.");
                    if (result.delivery === "NOT_NEEDED") reload();
                  })}>Resend activation</button>}
                {operations.filter(({ action, permission }) => item.lifecycleActions.includes(action) && can(permission))
                  .map(({ action, label }) => <button key={action} className="button button-small" disabled={busy}
                    onClick={() => setOperation({ account: item, action })}>{label}</button>)}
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
      {operation && <Modal title={titleCase(operation.action)} description={operation.account.username} onClose={() => setOperation(undefined)}>
        {error && <Alert>{error}</Alert>}
        <form className="modal-form" onSubmit={change}>
          <label><span>Reason</span><textarea name="reason" required maxLength={2000} /></label>
          <button className="button button-primary" disabled={busy}>Apply</button>
        </form>
      </Modal>}
      {selected && <Modal title="Role grants" description={selected.username} onClose={() => setSelected(undefined)}>
        {error && <Alert>{error}</Alert>}
        {notice && <Alert type="info">{notice}</Alert>}
        {optionsError && canAssignRole && <Alert>{optionsError}</Alert>}
        {grants.length === 0 && <p>No role grants.</p>}
        <ul>{grants.map((item) => <li key={item.id}>
          {item.role} · {formatDateTime(item.effectiveFrom)} to {item.effectiveTo ? formatDateTime(item.effectiveTo) : "open"}
          {canAssignRole && options?.revocableGrantIds.includes(item.id) &&
            <button className="text-button" disabled={busy} onClick={() => revoke(item)}>Revoke</button>}
        </li>)}</ul>
        {canAssignRole && !options && !optionsError && <LoadingState label="Checking role grants…" />}
        {canAssignRole && options?.canAssign && <form className="modal-form" onSubmit={grant}>
          <label><span>Starts (local time, optional)</span><input type="datetime-local" name="effectiveFrom" value={effectiveFrom}
            onChange={(event) => {
              setEffectiveFrom(event.target.value);
              setOptions({ ...options, roles: [] });
            }} /></label>
          <label><span>Ends (local time, optional)</span><input type="datetime-local" name="effectiveTo" value={effectiveTo}
            onChange={(event) => {
              setEffectiveTo(event.target.value);
              setOptions({ ...options, roles: [] });
            }} /></label>
          <label><span>Role</span><select name="role" required disabled={options.roles.length === 0}>
            <option value="">{options.roles.length ? "Choose a role" : "No roles available for this period"}</option>
            {options.roles.map((role) => <option key={role.id} value={role.id}>{role.name}</option>)}
          </select></label>
          <label><span>Reason</span><textarea name="reason" required maxLength={2000} /></label>
          <button className="button button-primary" disabled={busy || options.roles.length === 0}>Save role grant</button>
        </form>}
      </Modal>}
    </div>
  );
}
