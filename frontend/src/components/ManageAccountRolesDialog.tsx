import { roleLabel } from "../locale/labels.ts";
import { vi } from "../locale/vi.ts";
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

function grantStatus(grant: RoleGrant, now: number) {
  const start = Date.parse(grant.effectiveFrom);
  const end = grant.effectiveTo ? Date.parse(grant.effectiveTo) : Infinity;
  if (grant.revokedBy && (end <= now || end <= start)) return "Đã thu hồi";
  if (!grant.roleActive) return "Vai trò ngừng hoạt động";
  if (start > now) return "Sắp có hiệu lực";
  return end <= now ? "Đã kết thúc" : "Trong thời hạn";
}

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
  const periodError = from && !Number.isFinite(Date.parse(from)) || to && !Number.isFinite(Date.parse(to)) ? "Nhập ngày và giờ hợp lệ."
    : from && to && Date.parse(to) <= Date.parse(from) ? "Thời điểm kết thúc phải sau thời điểm bắt đầu." : "";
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
    if (confirmation.kind === "revoke" && !revokeReason.trim()) { setError("Nhập lý do thu hồi vai trò."); return; }
    submitting.current = true; setBusy(true); setError("");
    try {
      if (confirmation.kind === "grant") await accessApi.grant(account.accountId, {roleId: confirmation.role.id, reason: confirmation.reason, effectiveFrom: confirmation.from, effectiveTo: confirmation.to});
      else await accessApi.revoke(account.accountId, confirmation.grant.id, revokeReason.trim());
      setNotice(confirmation.kind === "grant" ? "Đã cấp vai trò." : "Đã thu hồi vai trò.");
      setConfirmation(undefined); setReason(""); setRoleId(""); setRevokeReason("");
      setRevision(value => value + 1); onChanged();
    } catch (failure) { setError(errorMessage(failure)); setConfirmation(undefined); setRevision(value => value + 1); onChanged(); }
    finally { submitting.current = false; setBusy(false); }
  }
  return <AccountDialog title={vi.access.manageSupplementaryRoles} busy={busy} onClose={onClose}>
    <div className="modal-form account-role-manager" aria-busy={busy}>
      <div className="lifecycle-target"><strong>{account.fullName || account.username}{account.employeeCode && ` · ${account.employeeCode}`}</strong><p>{account.username}</p></div>
      {error && <Alert>{error}</Alert>}{notice && <Alert type="success">{notice}</Alert>}
      {confirmation ? <form className="role-confirmation" onSubmit={event => void execute(event)}>
        <h3>{confirmation.kind === "grant" ? "Xác nhận cấp vai trò" : "Thu hồi vai trò"}</h3>
        <p><strong>{confirmation.kind === "grant" ? roleLabel(confirmation.role.code, confirmation.role.name) : roleLabel(confirmation.grant.role)}</strong> · {titleCase(confirmation.kind === "grant" ? confirmation.role.scope : confirmation.grant.scope)}</p>
        {confirmation.kind === "grant" ? <><p>{confirmation.from ? formatDateTime(confirmation.from) : "Có hiệu lực ngay"} → {confirmation.to ? formatDateTime(confirmation.to) : "Không thời hạn"}</p><p className="role-reason">{confirmation.reason}</p></>
          : <><p>Quyền được cấp sẽ hết hiệu lực ngay. Nếu chưa đến ngày bắt đầu, lần cấp này sẽ bị hủy. Các vai trò khác không thay đổi.</p><label><span>Lý do *</span><textarea name="revokeReason" required maxLength={2000} value={revokeReason} disabled={busy} onChange={event => setRevokeReason(event.target.value)} /></label></>}
        <p className="field-hint">Tất cả các phiên hiện tại của tài khoản này sẽ đăng xuất.</p>
        <div className="modal-footer"><button type="button" className="button button-secondary" disabled={busy} onClick={() => setConfirmation(undefined)}>{vi.common.back}</button>
          <button className="button button-primary" disabled={busy || confirmation.kind === "revoke" && !revokeReason.trim()}>{busy ? vi.common.saving : confirmation.kind === "grant" ? "Xác nhận cấp" : "Xác nhận thu hồi"}</button></div>
      </form> : <>
        <h3>Lịch sử cấp vai trò</h3>
        {periodError ? <Alert>{periodError}</Alert> : !current ? <LoadingState label="Đang kiểm tra vai trò đã cấp…" /> : current.error ? <><Alert>{current.error}</Alert><button className="button button-secondary" onClick={() => setRevision(value => value + 1)}>{vi.common.retry}</button></>
          : !current.grants?.length ? <p>Chưa cấp vai trò bổ sung.</p>
          : <ul className="account-role-history">{current.grants.map(grant => <li key={grant.id}>
            <div className="role-history-heading"><strong>{roleLabel(grant.role)}</strong><span>{grantStatus(grant, clock)}</span></div>
            <p>{vi.access.defaultScope} {titleCase(grant.scope)}</p><p>{formatDateTime(grant.effectiveFrom)} → {grant.effectiveTo ? formatDateTime(grant.effectiveTo) : "Không thời hạn"}</p>
            <p>Người cấp {grant.grantedBy}{grant.revokedBy && ` · Người thu hồi ${grant.revokedBy}`}</p><p className="role-reason">{grant.reason}</p>
            {grant.hrAppointmentId !== null && <p>Nhiệm kỳ trưởng bộ phận nhân sự số {grant.hrAppointmentId}</p>}
            {options?.revocableGrantIds.includes(grant.id) && <button className="button button-small" onClick={() => { setConfirmation({kind: "revoke", grant}); setRevokeReason(""); setError(""); setNotice(""); }}>Thu hồi vai trò</button>}
          </li>)}</ul>}
        {showGrantForm && <form className="role-grant-form" onSubmit={prepare}>
          <h3>Cấp vai trò bổ sung</h3>
          <label><span>{vi.access.roles}</span><select name="role" required value={selectedRole ? roleId : ""} disabled={!availableRoles.length} onChange={event => setRoleId(event.target.value)}><option value="">{availableRoles.length ? "Chọn vai trò đang hoạt động và đủ điều kiện" : "Không có vai trò phù hợp trong khoảng này"}</option>{availableRoles.map(role => <option key={role.id} value={role.id}>{roleLabel(role.code, role.name)}</option>)}</select></label>
          <label><span>{vi.access.defaultScope}</span><input readOnly value={selectedRole ? titleCase(selectedRole.scope) : "Chọn vai trò"} /></label>
          <div className="role-date-fields"><label><span>Hiệu lực từ (giờ địa phương, không bắt buộc)</span><input type="datetime-local" name="effectiveFrom" value={from} onChange={event => setFrom(event.target.value)} /></label><label><span>Hiệu lực đến (giờ địa phương, không bắt buộc)</span><input type="datetime-local" name="effectiveTo" value={to} onChange={event => setTo(event.target.value)} /></label></div>
          <label><span>Lý do *</span><textarea name="reason" required maxLength={2000} value={reason} onChange={event => setReason(event.target.value)} /></label>
          <button className="button button-primary" disabled={!selectedRole || !reason.trim() || !!periodError}>Kiểm tra trước khi cấp</button>
        </form>}
        {!options?.canAssign && current?.grants && <p>Bạn có thể xem các vai trò đã cấp. Hiện không thể cấp thêm vai trò cho tài khoản này.</p>}
      </>}
      <div className="modal-footer"><button className="button button-secondary" data-cancel disabled={busy} onClick={onClose}>{vi.common.close}</button></div>
    </div>
  </AccountDialog>;
}
