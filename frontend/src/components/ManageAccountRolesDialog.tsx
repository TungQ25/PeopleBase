import { useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import { accessApi } from "../api/peoplebase";
import { errorMessage } from "../api/client";
import type { Account, RoleGrant, RoleGrantOptions } from "../types";
import { useAuth } from "../context/AuthContext";
import { formatDateTime, titleCase } from "../utils/format";
import { AccountDialog } from "./AccountDialog";
import { Alert, LoadingState } from "./Common";
import "./ManageAccountRolesDialog.css";

type Confirmation = {kind: "grant"; role: RoleGrantOptions["roles"][number]; reason: string; from?: string; to?: string} | {kind: "revoke"; grant: RoleGrant};
export function ManageAccountRolesDialog({ account, onClose, onChanged }: {account: Account; onClose: () => void; onChanged: () => void}) {
  const { account: actor } = useAuth();
  const [revision, setRevision] = useState(0);
  const [from, setFrom] = useState(""); const [to, setTo] = useState("");
  const [reason, setReason] = useState(""); const [roleId, setRoleId] = useState("");
  const [confirmation, setConfirmation] = useState<Confirmation>();
  const [revokeReason, setRevokeReason] = useState("");
  const [busy, setBusy] = useState(false); const submitting = useRef(false);
  const [clock, setClock] = useState(() => Date.now());
  useEffect(() => { const timer = window.setInterval(() => setClock(Date.now()), 1000); return () => window.clearInterval(timer); }, []);
  const [error, setError] = useState(""); const [notice, setNotice] = useState("");
  const key = JSON.stringify([account.accountId, from, to, revision, actor?.grants]);
  const [state, setState] = useState<{key: string; grants?: RoleGrant[]; options?: RoleGrantOptions; error?: string}>();
  const periodError = from && !Number.isFinite(Date.parse(from)) || to && !Number.isFinite(Date.parse(to)) ? "Enter a valid date and time."
    : from && to && Date.parse(to) <= Date.parse(from) ? "End must be after start." : "";
  useEffect(() => {
    if (periodError) return;
    let active = true;
    const timer = window.setTimeout(() => {
      Promise.all([accessApi.grants(account.accountId), accessApi.grantOptions(account.accountId, from ? new Date(from).toISOString() : "", to ? new Date(to).toISOString() : "")])
        .then(([grants, options]) => { if (active) setState({key, grants, options}); })
        .catch(failure => { if (active) setState({key, error: errorMessage(failure)}); });
    }, 150);
    return () => { active = false; window.clearTimeout(timer); };
  }, [account.accountId, from, to, key, periodError]);
  const current = state?.key === key ? state : undefined;
  const options = current?.options;
  const availableRoles = options?.roles ?? [];
  const showGrantForm = (options ?? state?.options)?.canAssign;
  const selectedRole = options?.roles.find(role => String(role.id) === roleId);
  function prepare(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setError(""); setNotice("");
    if (!selectedRole || !reason.trim() || periodError) return;
    setConfirmation({kind: "grant", role: selectedRole, reason: reason.trim(), from: from ? new Date(from).toISOString() : undefined, to: to ? new Date(to).toISOString() : undefined});
  }
  async function execute(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (submitting.current || !confirmation) return;
    if (confirmation.kind === "revoke" && !revokeReason.trim()) { setError("Enter a reason for revoking this role."); return; }
    submitting.current = true; setBusy(true); setError("");
    try {
      if (confirmation.kind === "grant") await accessApi.grant(account.accountId, {roleId: confirmation.role.id, reason: confirmation.reason, effectiveFrom: confirmation.from, effectiveTo: confirmation.to});
      else await accessApi.revoke(account.accountId, confirmation.grant.id, revokeReason.trim());
      setNotice(confirmation.kind === "grant" ? "Role grant saved." : "Role grant revoked.");
      setConfirmation(undefined); setReason(""); setRoleId(""); setRevokeReason("");
      setRevision(value => value + 1); onChanged();
    } catch (failure) { setError(errorMessage(failure)); setConfirmation(undefined); setRevision(value => value + 1); onChanged(); }
    finally { submitting.current = false; setBusy(false); }
  }
  return <AccountDialog title="Manage Supplementary Roles" busy={busy} onClose={onClose}>
    <div className="modal-form account-role-manager" aria-busy={busy}>
      <div className="lifecycle-target"><strong>{account.fullName || account.username}{account.employeeCode && ` · ${account.employeeCode}`}</strong><p>{account.username}</p></div>
      {error && <Alert>{error}</Alert>}{notice && <Alert type="success">{notice}</Alert>}
      {confirmation ? <form className="role-confirmation" onSubmit={event => void execute(event)}>
        <h3>{confirmation.kind === "grant" ? "Confirm Role Grant" : "Revoke Role"}</h3>
        <p><strong>{confirmation.kind === "grant" ? confirmation.role.name : confirmation.grant.role}</strong> · {titleCase(confirmation.kind === "grant" ? confirmation.role.scope : confirmation.grant.scope)}</p>
        {confirmation.kind === "grant" ? <><p>{confirmation.from ? formatDateTime(confirmation.from) : "Starts immediately"} → {confirmation.to ? formatDateTime(confirmation.to) : "Open-ended"}</p><p className="role-reason">{confirmation.reason}</p></>
          : <><p>End this grant now. A future grant will be cancelled. Other role grants remain unchanged.</p><label><span>Reason *</span><textarea name="revokeReason" required maxLength={2000} value={revokeReason} disabled={busy} onChange={event => setRevokeReason(event.target.value)} /></label></>}
        <p className="field-hint">Existing sessions for this account will be signed out.</p>
        <div className="modal-footer"><button type="button" className="button button-secondary" disabled={busy} onClick={() => setConfirmation(undefined)}>Back</button>
          <button className="button button-primary" disabled={busy || confirmation.kind === "revoke" && !revokeReason.trim()}>{busy ? "Saving…" : confirmation.kind === "grant" ? "Confirm Grant" : "Confirm Revoke"}</button></div>
      </form> : <>
        <h3>Role Grant History</h3>
        {periodError ? <Alert>{periodError}</Alert> : !current ? <LoadingState label="Checking role grants…" /> : current.error ? <><Alert>{current.error}</Alert><button className="button button-secondary" onClick={() => setRevision(value => value + 1)}>Retry</button></>
          : !current.grants?.length ? <p>No supplementary role grants.</p>
          : <ul className="account-role-history">{current.grants.map(grant => <li key={grant.id}>
            <div className="role-history-heading"><strong>{grant.role}</strong><span>{grant.revokedBy ? "Revoked" : !grant.roleActive ? "Role inactive" : Date.parse(grant.effectiveFrom) > clock ? "Scheduled" : grant.effectiveTo && Date.parse(grant.effectiveTo) <= clock ? "Ended" : "In period"}</span></div>
            <p>Default Scope: {titleCase(grant.scope)}</p><p>{formatDateTime(grant.effectiveFrom)} → {grant.effectiveTo ? formatDateTime(grant.effectiveTo) : "Open-ended"}</p>
            <p>Granted by {grant.grantedBy}{grant.revokedBy && ` · Revoked by ${grant.revokedBy}`}</p><p className="role-reason">{grant.reason}</p>
            {grant.hrAppointmentId !== null && <p>HR Head appointment #{grant.hrAppointmentId}</p>}
            {options?.revocableGrantIds.includes(grant.id) && <button className="button button-small" onClick={() => { setConfirmation({kind: "revoke", grant}); setRevokeReason(""); setError(""); setNotice(""); }}>Revoke Role</button>}
          </li>)}</ul>}
        {showGrantForm && <form className="role-grant-form" onSubmit={prepare}>
          <h3>Grant Supplementary Role</h3>
          <label><span>Role</span><select name="role" required value={selectedRole ? roleId : ""} disabled={!availableRoles.length} onChange={event => setRoleId(event.target.value)}><option value="">{availableRoles.length ? "Select eligible active role" : "No roles available for this period"}</option>{availableRoles.map(role => <option key={role.id} value={role.id}>{role.name}</option>)}</select></label>
          <label><span>Default Scope</span><input readOnly value={selectedRole ? titleCase(selectedRole.scope) : "Select a role"} /></label>
          <div className="role-date-fields"><label><span>Effective From (local time, optional)</span><input type="datetime-local" name="effectiveFrom" value={from} onChange={event => setFrom(event.target.value)} /></label><label><span>Effective To (local time, optional)</span><input type="datetime-local" name="effectiveTo" value={to} onChange={event => setTo(event.target.value)} /></label></div>
          <label><span>Reason *</span><textarea name="reason" required maxLength={2000} value={reason} onChange={event => setReason(event.target.value)} /></label>
          <button className="button button-primary" disabled={!selectedRole || !reason.trim() || !!periodError}>Review Grant</button>
        </form>}
        {!options?.canAssign && current?.grants && <p>Role grants are available to review. No new role grants are available for this account.</p>}
      </>}
      <div className="modal-footer"><button className="button button-secondary" data-cancel disabled={busy} onClick={onClose}>Close</button></div>
    </div>
  </AccountDialog>;
}
