import { useEffect, useState } from "react";
import type { FormEvent } from "react";
import { accountApi, accessApi } from "../api/peoplebase";
import { errorMessage } from "../api/client";
import { Alert, LoadingState, Modal, PageHeader, StatusBadge } from "../components/Common";
import { useAuth } from "../context/AuthContext";
import type { Account, AccountLifecycleAction, RoleGrant, RoleGrantOptions } from "../types";
import { formatDateTime, titleCase } from "../utils/format";

const operations: { action: AccountLifecycleAction; permission: string; label: string }[] = [
  { action: "LOCK", permission: "account.lock", label: "Lock" },
  { action: "UNLOCK", permission: "account.unlock", label: "Unlock" },
  { action: "DISABLE", permission: "account.disable", label: "Disable" },
  { action: "REVOKE_SESSIONS", permission: "account.revoke_sessions", label: "Revoke sessions" },
];

export function AccountsPage() {
  const { account: current, can } = useAuth();
  const [accounts, setAccounts] = useState<Account[] | null>(null);
  const [search, setSearch] = useState("");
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
    accountApi.list().then((items) => { if (active) setAccounts(items); })
      .catch((failure) => { if (active) setError(errorMessage(failure)); });
    return () => { active = false; };
  }, []);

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
      const updated = await accountApi.lifecycle(operation.account.accountId, operation.action, reason);
      setAccounts((items) => items?.map((item) => item.accountId === updated.accountId ? updated : item) ?? []);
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
      setAccounts(await accountApi.list());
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
      setAccounts(await accountApi.list());
    });
  }

  const visible = accounts?.filter((item) => [item.username, item.fullName, item.employeeCode, ...item.roles]
    .some((field) => field?.toLowerCase().includes(search.trim().toLowerCase())));

  return (
    <div className="page">
      <PageHeader title="Accounts" />
      {error && !selected && !operation && <Alert>{error}</Alert>}
      {notice && !selected && <Alert type="info">{notice}</Alert>}
      <section className="panel list-panel">
        <div className="list-toolbar">
          <input aria-label="Search accounts" value={search} onChange={(event) => setSearch(event.target.value)} placeholder="Search accounts" />
        </div>
        {!visible && !error && <LoadingState />}
        {visible && <div className="table-wrap"><table className="employee-table">
          <thead><tr><th>Account</th><th>Employee</th><th>Additional roles</th><th>Status</th><th>Actions</th></tr></thead>
          <tbody>{visible.map((item) => (
            <tr key={item.accountId}>
              <td>{item.username}<small className="table-secondary">{titleCase(item.accountType)}</small></td>
              <td>{item.fullName ?? "—"}</td><td>{item.roles.join(", ") || "—"}</td><td><StatusBadge value={item.status} /></td>
              <td><div className="row-actions">
                {item.accountType === "MEMBER" &&
                  <button className="button button-small" disabled={busy} onClick={() => openGrants(item)}>Role grants</button>}
                {item.canResendActivation && can("account.resend_activation") &&
                  <button className="button button-small" disabled={busy} onClick={() => void perform(async () => {
                    const result = await accountApi.resend(item.accountId);
                    setNotice(result.delivery === "SENT" ? "Activation email sent."
                      : result.delivery === "UNSENT" ? "Email could not be sent. You can try again."
                      : "A link is already available or this account is no longer pending.");
                    if (result.delivery === "NOT_NEEDED") setAccounts(await accountApi.list());
                  })}>Resend activation</button>}
                {operations.filter(({ action, permission }) => item.lifecycleActions.includes(action) && can(permission))
                  .map(({ action, label }) => <button key={action} className="button button-small" disabled={busy}
                    onClick={() => setOperation({ account: item, action })}>{label}</button>)}
              </div></td>
            </tr>
          ))}</tbody>
        </table></div>}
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
