import { vi } from "../locale/vi.ts";
import { useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import { accountApi } from "../api/peoplebase";
import { ApiRequestError, errorMessage } from "../api/client";
import type { Account, ActivationOptions } from "../types";
import { Alert, LoadingState } from "./Common";
import { AccountDialog } from "./AccountDialog";

export function ResendActivationDialog({ account, onClose, onChanged }: {account: Account; onClose: () => void; onChanged: () => void}) {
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
    accountApi.activationOptions(account.accountId).then(options => { if (active) setState({revision, options, receivedAt: Date.now()}); })
      .catch(failure => { if (active) setState({revision, receivedAt: Date.now(), error: errorMessage(failure)}); });
    return () => { active = false; };
  }, [account.accountId, revision]);
  const current = state?.revision === revision ? state : undefined;
  const options = current?.options;
  const seconds = options?.retryAt ? Math.max(0, Math.ceil((Date.parse(options.retryAt) - Date.parse(options.serverTime) - Math.max(0, clock - (current?.receivedAt ?? clock))) / 1000)) : 0;
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (submitting.current || !options?.eligible || seconds || blocked) return;
    submitting.current = true; setBusy(true); setError(""); setNotice("");
    try {
      const result = await accountApi.resend(account.accountId, reason.trim() || undefined);
      setNotice(result.delivery === "SENT" ? "Đã gửi hướng dẫn kích hoạt đến email cá nhân ở trên."
        : result.delivery === "UNSENT" ? "Không gửi được email kích hoạt. Bạn có thể thử lại."
        : "Đã có liên kết kích hoạt hoặc tài khoản không còn đủ điều kiện.");
      setRevision(value => value + 1); onChanged();
    } catch (failure) {
      setError(errorMessage(failure));
      if (failure instanceof ApiRequestError && [403, 404].includes(failure.status)) { setBlocked(true); onChanged(); }
    } finally { submitting.current = false; setBusy(false); }
  }
  return <AccountDialog title={vi.access.resendActivation} busy={busy} onClose={onClose}>
    <form className="modal-form" onSubmit={event => void submit(event)} aria-busy={busy}>
      <div className="lifecycle-target"><strong>{account.fullName || account.username}{account.employeeCode && ` · ${account.employeeCode}`}</strong><p>{account.username}</p></div>
      <label><span>Kết quả dự kiến</span><output className="activation-result">Vẫn chờ kích hoạt</output></label>
      <p className="lifecycle-impact">Gửi hướng dẫn kích hoạt đến email cá nhân của chủ tài khoản. Trạng thái tài khoản và nhân viên không thay đổi.</p>
      {!current ? <LoadingState label="Đang kiểm tra điều kiện kích hoạt…" /> : current.error ? <><Alert>{current.error}</Alert><button type="button" className="button button-secondary" onClick={() => setRevision(value => value + 1)}>{vi.common.retry}</button></>
        : !options?.eligible ? <Alert type="info">Tài khoản không còn đủ điều kiện kích hoạt. Hãy đóng hộp thoại để kiểm tra lại.</Alert>
        : <label><span>Địa chỉ nhận email</span><input readOnly value={options.destination ?? "Chưa có email cá nhân"} /></label>}
      <label><span>Lý do (không bắt buộc)</span><textarea name="reason" value={reason} maxLength={2000} disabled={busy || blocked} onChange={event => setReason(event.target.value)} placeholder={vi.common.enterReason} /></label>
      {notice && <Alert type="info">{notice}</Alert>}{error && <Alert>{error}</Alert>}
      {seconds > 0 && <p role="status">Có thể gửi lại sau {seconds} giây.</p>}
      <div className="modal-footer"><button type="button" className="button button-secondary" data-cancel disabled={busy} onClick={onClose}>{vi.common.close}</button>
        <button className="button button-primary" disabled={busy || blocked || !options?.eligible || !options.destination || seconds > 0}>{busy ? vi.common.sending : vi.access.resendActivation}</button></div>
    </form>
  </AccountDialog>;
}
