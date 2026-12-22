import { vi } from "../locale/vi.ts";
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
  LOCK: "Chặn đăng nhập và đăng xuất tất cả các phiên hiện tại. Trạng thái nhân viên không thay đổi.",
  UNLOCK: "Cho phép tài khoản đủ điều kiện đăng nhập trở lại. Các phiên đã đăng xuất vẫn không còn hiệu lực.",
  DISABLE: "Chặn truy cập và đăng xuất tất cả các phiên hiện tại. Hồ sơ nhân viên, vai trò đã cấp và nhật ký hoạt động vẫn được giữ nguyên. Bạn không thể hoàn tác tại đây.",
  REVOKE_SESSIONS: "Đăng xuất tất cả các phiên hiện tại. Trạng thái tài khoản và nhân viên không thay đổi.",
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
  const title = action === "REVOKE_SESSIONS" ? "Thu hồi phiên đăng nhập" : `${label} tài khoản`;
  const next = action === "LOCK" ? "LOCKED" : action === "UNLOCK" ? "ACTIVE" : action === "DISABLE" ? "DISABLED" : account.status;

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (submitting.current || blocked) return;
    if (!reason.trim()) { setError("Nhập lý do thực hiện thao tác này."); return; }
    submitting.current = true;
    setBusy(true); setError("");
    try {
      await accountApi.lifecycle(account.accountId, action, reason.trim(), account.version);
      onSuccess(action === "LOCK" ? "Đã khóa tài khoản." : action === "UNLOCK" ? "Đã mở khóa tài khoản." : action === "DISABLE" ? "Đã vô hiệu hóa tài khoản." : "Đã thu hồi các phiên đăng nhập.");
    } catch (failure) {
      const status = failure instanceof ApiRequestError ? failure.status : undefined;
      setError(status === 409 ? "Tài khoản đã thay đổi. Hãy đóng hộp thoại và kiểm tra thông tin mới trước khi thử lại."
        : status === 403 ? "Bạn không còn quyền thực hiện thao tác này. Hãy đóng hộp thoại để kiểm tra lại tài khoản."
        : status === 404 ? "Tài khoản không còn khả dụng. Hãy đóng hộp thoại để tải lại trang." : errorMessage(failure));
      if (status === 403 || status === 404 || status === 409) { setBlocked(true); onInvalidate(); }
    } finally { submitting.current = false; setBusy(false); }
  }

  return <AccountDialog title={title} busy={busy} onClose={onClose}>
      <form className="modal-form" onSubmit={event => void submit(event)} aria-busy={busy}>
        <div className="lifecycle-target"><strong>{account.fullName || account.username}{account.employeeCode && ` · ${account.employeeCode}`}</strong>
          <p>{account.username} · {titleCase(account.status)} · {titleCase(account.accountType)}</p></div>
        <label><span>Kết quả dự kiến</span><input readOnly value={action === "REVOKE_SESSIONS" ? "Đăng xuất tất cả các phiên" : `${titleCase(account.status)} → ${titleCase(next)}`} /></label>
        <p className="lifecycle-impact">{impact[action]}</p>
        <label><span>{vi.common.reason} <span aria-hidden="true">*</span></span><textarea name="reason" value={reason} required maxLength={2000}
          disabled={busy || blocked} onChange={event => setReason(event.target.value)} placeholder={vi.common.enterReason} aria-describedby="lifecycle-reason-help" /></label>
        <p id="lifecycle-reason-help" className="field-hint">Bắt buộc, tối đa 2.000 ký tự.</p>
        {error && <Alert>{error}</Alert>}
        <div className="modal-footer"><button type="button" className="button button-secondary" data-cancel disabled={busy} onClick={onClose}>{blocked ? "Đóng và kiểm tra lại" : vi.common.cancel}</button>
          <button className={"button button-primary" + (action === "DISABLE" ? " lifecycle-danger" : "")} disabled={busy || blocked || !reason.trim()}>{busy ? vi.common.sending : title}</button></div>
      </form>
  </AccountDialog>;
}
