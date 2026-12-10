import { useRef, useState } from "react";
import type { FormEvent } from "react";
import { accountApi } from "../api/peoplebase";
import { ApiRequestError, errorMessage } from "../api/client";
import { Alert } from "./Common";
import { AccountDialog } from "./AccountDialog";
import type { Account, AccountLifecycleAction } from "../types";
import { titleCase } from "../utils/format";
import { accountOperations } from "../utils/accountLifecycle";
import "./AccountLifecycleDialog.css";

const impact = {
  LOCK: "Block sign-in and sign out all current sessions. Employee status remains unchanged.",
  UNLOCK: "Restore sign-in for an eligible account. Previously signed-out sessions remain invalid.",
  DISABLE: "Block account access and sign out all current sessions. Employee records, role grants and audit history are preserved. This action cannot be undone here.",
  REVOKE_SESSIONS: "Sign out all current sessions. Account and employee status remain unchanged.",
};

export function AccountLifecycleDialog({ account, action, onClose, onSuccess, onInvalidate }: {
  account: Account; action: AccountLifecycleAction; onClose: () => void;
  onSuccess: (message: string) => void; onInvalidate: () => void;
}) {
  const [reason, setReason] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [blocked, setBlocked] = useState(false);
  const submitting = useRef(false);
  const label = accountOperations.find(item => item.action === action)!.label;
  const title = action === "REVOKE_SESSIONS" ? "Revoke Sessions" : `${label} Account`;
  const next = action === "LOCK" ? "LOCKED" : action === "UNLOCK" ? "ACTIVE" : action === "DISABLE" ? "DISABLED" : account.status;

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (submitting.current || blocked) return;
    if (!reason.trim()) { setError("Enter a reason for this action."); return; }
    submitting.current = true;
    setBusy(true); setError("");
    try {
      await accountApi.lifecycle(account.accountId, action, reason.trim(), account.version);
      onSuccess(action === "LOCK" ? "Account locked." : action === "UNLOCK" ? "Account unlocked." : action === "DISABLE" ? "Account disabled." : "Sessions revoked.");
    } catch (failure) {
      const status = failure instanceof ApiRequestError ? failure.status : undefined;
      setError(status === 409 ? "This account changed since you opened it. Close this dialog and review the refreshed account before trying again."
        : status === 403 ? "You no longer have permission to perform this action. Close this dialog to review the account."
        : status === 404 ? "This account is no longer available. Close this dialog to refresh the page." : errorMessage(failure));
      if (status === 403 || status === 404 || status === 409) { setBlocked(true); onInvalidate(); }
    } finally { submitting.current = false; setBusy(false); }
  }

  return <AccountDialog title={title} busy={busy} onClose={onClose}>
      <form className="modal-form" onSubmit={event => void submit(event)} aria-busy={busy}>
        <div className="lifecycle-target"><strong>{account.fullName || account.username}{account.employeeCode && ` · ${account.employeeCode}`}</strong>
          <p>{account.username} · {titleCase(account.status)} · {titleCase(account.accountType)}</p></div>
        <label><span>Expected result</span><input readOnly value={action === "REVOKE_SESSIONS" ? "All sessions signed out" : `${titleCase(account.status)} → ${titleCase(next)}`} /></label>
        <p className="lifecycle-impact">{impact[action]}</p>
        <label><span>Reason <span aria-hidden="true">*</span></span><textarea name="reason" value={reason} required maxLength={2000}
          disabled={busy || blocked} onChange={event => setReason(event.target.value)} placeholder="Enter reason" aria-describedby="lifecycle-reason-help" /></label>
        <p id="lifecycle-reason-help" className="field-hint">Required, up to 2,000 characters.</p>
        {error && <Alert>{error}</Alert>}
        <div className="modal-footer"><button type="button" className="button button-secondary" data-cancel disabled={busy} onClick={onClose}>{blocked ? "Close and review" : "Cancel"}</button>
          <button className={"button button-primary" + (action === "DISABLE" ? " lifecycle-danger" : "")} disabled={busy || blocked || !reason.trim()}>{busy ? "Submitting…" : title}</button></div>
      </form>
  </AccountDialog>;
}
