import { useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import { accountApi } from "../api/peoplebase";
import { ApiRequestError, errorMessage } from "../api/client";
import type { Account, ActivationOptions } from "../types";
import { Alert, LoadingState } from "./Common";
import { AccountDialog } from "./AccountDialog";

export function AdminResetPasswordDialog({ account, onClose, onChanged }: {account: Account; onClose: () => void; onChanged: () => void}) {
  const [revision, setRevision] = useState(0);
  const [state, setState] = useState<{revision: number; options?: ActivationOptions; receivedAt: number; error?: string}>();
  const [reason, setReason] = useState("");
  const [notice, setNotice] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [blocked, setBlocked] = useState(false);
  const [clock, setClock] = useState(() => Date.now());
  const submitting = useRef(false);
  useEffect(() => { const timer = window.setInterval(() => setClock(Date.now()), 1000); return () => window.clearInterval(timer); }, []);
  useEffect(() => {
    let active = true;
    accountApi.passwordResetOptions(account.accountId).then(options => { if (active) setState({revision, options, receivedAt: Date.now()}); })
      .catch(failure => { if (active) setState({revision, receivedAt: Date.now(), error: errorMessage(failure)}); });
    return () => { active = false; };
  }, [account.accountId, revision]);
  const current = state?.revision === revision ? state : undefined;
  const options = current?.options;
  const seconds = options?.retryAt ? Math.max(0, Math.ceil((Date.parse(options.retryAt) - Date.parse(options.serverTime) - Math.max(0, clock - (current?.receivedAt ?? clock))) / 1000)) : 0;
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (submitting.current || !options?.eligible || seconds || blocked) return;
    if (!reason.trim()) { setError("Enter a reason for resetting this account's password."); return; }
    submitting.current = true; setBusy(true); setError(""); setNotice("");
    try {
      const result = await accountApi.resetPassword(account.accountId, reason.trim());
      setNotice(result.delivery === "SENT" ? "Password reset instructions sent to the personal email shown above. The user can set their own password using the link."
        : result.delivery === "UNSENT" ? "The password reset email could not be sent. You can try again."
        : "A password reset link is already available. Please wait before sending another.");
      setRevision(value => value + 1); onChanged();
    } catch (failure) {
      setError(errorMessage(failure));
      if (failure instanceof ApiRequestError && [400, 403, 404].includes(failure.status)) { setBlocked(true); onChanged(); }
    } finally { submitting.current = false; setBusy(false); }
  }
  return <AccountDialog title="Admin Reset Password" busy={busy} onClose={onClose}>
    <form className="modal-form" onSubmit={event => void submit(event)} aria-busy={busy}>
      <div className="lifecycle-target"><strong>{account.fullName || account.username}{account.employeeCode && ` · ${account.employeeCode}`}</strong><p>{account.username}</p></div>
      <label><span>Expected result</span><output className="activation-result">No automatic status change</output></label>
      <p className="lifecycle-impact">Send a secure reset link valid for 30 minutes. The user chooses a new password. All their current sessions will be signed out when the password is reset successfully. Account and employee status remain unchanged.</p>
      <label><span>Reason *</span><textarea name="reason" value={reason} required maxLength={2000} disabled={busy || blocked} onChange={event => setReason(event.target.value)} placeholder="Enter reason" /></label>
      {!current ? <LoadingState label="Checking password reset availability…" /> : current.error ? <><Alert>{current.error}</Alert><button type="button" className="button button-secondary" onClick={() => setRevision(value => value + 1)}>Retry</button></>
        : !options?.eligible ? <Alert type="info">This account is no longer eligible for a password reset. Close this dialog to review the account.</Alert>
        : <label><span>Delivery destination</span><input readOnly value={options.destination ?? "Personal email unavailable"} /></label>}
      {notice && <Alert type="info">{notice}</Alert>}{error && <Alert>{error}</Alert>}
      {seconds > 0 && <p role="status">You can send another link in {seconds} seconds.</p>}
      <div className="modal-footer"><button type="button" className="button button-secondary" data-cancel disabled={busy} onClick={onClose}>Close</button>
        <button className="button button-primary" disabled={busy || blocked || !reason.trim() || !options?.eligible || !options.destination || seconds > 0}>{busy ? "Sending…" : "Send Reset Instructions"}</button></div>
    </form>
  </AccountDialog>;
}
