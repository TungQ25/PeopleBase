import { useCallback, useEffect, useId, useRef, useState } from "react";
import type { FormEvent, KeyboardEvent } from "react";
import { Link } from "react-router-dom";
import { employeeApi } from "../api/peoplebase";
import { readSession } from "../api/session.ts";
import { ApiRequestError, errorMessage } from "../api/client";
import { Alert, LoadingState, Modal, PageHeader, StatusBadge } from "../components/Common";
import { Detail, EmployeeWork } from "../components/EmployeeDetails";
import { Icon } from "../components/Icon";
import { useAuth } from "../context/AuthContext";
import { displayCode, roleLabel } from "../locale/labels.ts";
import { formatDate, formatDateTime, initials } from "../utils/format";
import type { Account, Employee } from "../types";
import { canEditContact, contactErrors, contactFailure, contactPayload, profileQuickLinks } from "./profileModel.ts";
import "./ProfilePage.css";

const tabs = [
  ["overview", "Tổng quan"], ["employment", "Công việc"], ["account", "Tài khoản và bảo mật"],
] as const;
type Tab = typeof tabs[number][0];
type ProfileState = { kind: "loading" } | { kind: "ready"; employee: Employee } | { kind: "error"; message: string; status: number };

export function ProfilePage() {
  const { account } = useAuth();
  const token = readSession()?.accessToken;
  const [revision, reload] = useState(0);
  if (!account) return null;
  const context = JSON.stringify([account.accountId, account.employeeId, account.version, account.grants, account.roles, account.navigationContext, token, revision]);
  return <Profile key={context} account={account} token={token} reload={() => reload(value => value + 1)} />;
}

function Profile({ account, token, reload }: { account: Account; token?: string; reload: () => void }) {
  const { refreshAccount } = useAuth();
  const [state, setState] = useState<ProfileState>({ kind: "loading" });
  const [tab, setTab] = useState<Tab>("overview");
  const [editing, setEditing] = useState(false);
  const [saved, setSaved] = useState(false);
  const alive = useRef(true);
  const tabRefs = useRef<(HTMLButtonElement | null)[]>([]);
  const prefix = useId();
  const current = useCallback(() => alive.current && !!token && readSession()?.accessToken === token, [token]);

  useEffect(() => {
    alive.current = true;
    return () => { alive.current = false; };
  }, []);
  useEffect(() => {
    if (!account.employeeId || !token) return;
    const controller = new AbortController();
    employeeApi.me(controller.signal, token).then(employee => {
      if (!current() || controller.signal.aborted) return;
      if (employee.id !== account.employeeId || !employee.profileVisible) {
        setState({ kind: "error", status: 403, message: "Không thể xác minh hồ sơ cá nhân được phép xem." });
      } else setState({ kind: "ready", employee });
    }).catch(error => {
      if (current() && !controller.signal.aborted)
        setState({ kind: "error", status: error instanceof ApiRequestError ? error.status : 0, message: errorMessage(error) });
    });
    return () => controller.abort();
  }, [account.employeeId, token, current]);

  const employee = state.kind === "ready" ? state.employee : null;
  const editable = employee && canEditContact(account, employee);
  const links = profileQuickLinks(account);
  function tabKey(event: KeyboardEvent<HTMLButtonElement>, index: number) {
    let next: number;
    if (event.key === "ArrowRight") next = (index + 1) % tabs.length;
    else if (event.key === "ArrowLeft") next = (index + tabs.length - 1) % tabs.length;
    else if (event.key === "Home") next = 0;
    else if (event.key === "End") next = tabs.length - 1;
    else return;
    event.preventDefault(); setTab(tabs[next][0]); tabRefs.current[next]?.focus();
  }
  return <div className="page my-profile">
    <PageHeader eyebrow="Không gian cá nhân" title="Hồ sơ của tôi"
      description="Thông tin cá nhân, công việc và tài khoản hiện tại của bạn."
      action={editable && <button className="button button-primary" onClick={() => { setSaved(false); setEditing(true); }}>
        <Icon name="edit" /> Chỉnh sửa liên hệ
      </button>} />
    {!account.employeeId ? <section className="panel my-profile-empty">
      <h2>Chưa liên kết hồ sơ nhân viên</h2>
      <p>Tài khoản này chưa có hồ sơ nhân viên được liên kết.</p>
      <p>{account.username} · {displayCode(account.accountType)}</p>
      <Link to="/change-password" className="button button-secondary">Đổi mật khẩu</Link>
    </section> : state.kind === "loading" ? <LoadingState label="Đang tải hồ sơ của bạn…" />
      : state.kind === "error" ? <section className="panel my-profile-empty">
        <Alert>{state.status === 403 ? "Bạn không có quyền xem hồ sơ này theo phiên hiện tại." : state.message}</Alert>
        <button className="button button-secondary" onClick={() => { reload(); void refreshAccount().catch(() => undefined); }}>Tải lại hồ sơ</button>
      </section> : employee && <>
        {saved && <Alert type="success">Đã cập nhật thông tin liên hệ.</Alert>}
        <section className="panel my-profile-hero" aria-label="Tóm tắt hồ sơ">
          <div className="profile-avatar" aria-hidden="true">{initials(employee.fullName)}</div>
          <div className="my-profile-identity"><h2>{employee.fullName}</h2><p>{employee.employeeCode}{employee.positionName && ` · ${employee.positionName}`}</p></div>
          <StatusBadge value={employee.status} />
          <dl className="my-profile-hero-facts">
            <div><dt>Phòng ban</dt><dd>{employee.departmentName ?? "—"}</dd></div>
            <div><dt>Nhóm</dt><dd>{employee.teamName ?? "—"}</dd></div>
            <div><dt>Cấp quản lý</dt><dd>{employee.managementLevel ? displayCode(employee.managementLevel) : "—"}</dd></div>
          </dl>
        </section>
        <div className="panel my-profile-tabs" role="tablist" aria-label="Nội dung hồ sơ cá nhân">
          {tabs.map(([id, label], index) => <button key={id} id={`${prefix}-${id}`} role="tab" type="button"
            aria-selected={tab === id} aria-controls={`${prefix}-${id}-panel`} tabIndex={tab === id ? 0 : -1}
            ref={node => { tabRefs.current[index] = node; }} onClick={() => setTab(id)} onKeyDown={event => tabKey(event, index)}>{label}</button>)}
        </div>
        <section role="tabpanel" tabIndex={0} id={`${prefix}-overview-panel`} aria-labelledby={`${prefix}-overview`} hidden={tab !== "overview"}>
          <div className="my-profile-grid">
            <div className="my-profile-stack">
              <section className="panel detail-section"><h2>Thông tin cá nhân</h2>
                <p className="muted">Cập nhật số điện thoại và địa chỉ qua Chỉnh sửa liên hệ.</p>
                <dl className="details-list">
                  <Detail icon="calendar" label="Ngày sinh" value={formatDate(employee.dateOfBirth)} />
                  <Detail icon="user" label="Giới tính" value={displayCode(employee.gender)} />
                  <Detail icon="mail" label="Email cá nhân" value={employee.personalEmail || "—"} />
                  <Detail icon="phone" label="Số điện thoại cá nhân" value={employee.phone || "—"} />
                  <Detail icon="location" label="Địa chỉ hiện tại" value={employee.address || "—"} wide />
                </dl>
              </section>
              <section className="panel detail-section"><h2>Tóm tắt công việc</h2><dl className="details-list">
                <Detail icon="mail" label="Email công ty" value={employee.companyEmail || "—"} />
                <Detail icon="briefcase" label="Loại nhân viên" value={employee.employeeTypeName} />
                <Detail icon="calendar" label="Ngày dự kiến nhận việc" value={formatDate(employee.hireDate)} />
                <Detail icon="calendar" label="Ngày thực nhận việc" value={formatDate(employee.actualJoinDate)} />
              </dl></section>
            </div>
            <aside className="my-profile-stack" aria-label="Tài khoản và truy cập nhanh">
              <section className="panel detail-section"><h2>Tài khoản và quyền truy cập</h2><AccountFacts account={account} employee={employee} /></section>
              {links.length > 0 && <section className="panel detail-section"><h2>Truy cập nhanh</h2>
                <nav className="my-profile-links" aria-label="Truy cập nhanh cá nhân">{links.map(item => <Link to={item.to} key={item.id}>
                  <span>{item.label}</span><Icon name="chevronRight" />
                </Link>)}</nav>
              </section>}
            </aside>
          </div>
        </section>
        <section role="tabpanel" tabIndex={0} id={`${prefix}-employment-panel`} aria-labelledby={`${prefix}-employment`} hidden={tab !== "employment"}>
          <div className="my-profile-grid"><EmployeeWork employee={employee} readOnly showReporting={false} />
            <section className="panel detail-section my-profile-reporting"><h2>Tuyến quản lý</h2>
              <p className="muted">Theo phân công hiệu lực và quyền được xem.</p>
              <dl>{[["M1", employee.managerFullName], ["M2", employee.m2?.fullName], ["M3", employee.m3?.fullName]].map(([level, name]) =>
                <div key={level}><dt>Quản lý {level}</dt><dd>{name ?? (employee.managementLevel === "CEO" ? "Không áp dụng" : "Chưa có thông tin được cung cấp")}</dd></div>)}</dl>
              <p className="muted">Các cấp quản lý được giữ riêng theo hồ sơ hiện hành.</p>
            </section>
          </div>
        </section>
        <section role="tabpanel" tabIndex={0} id={`${prefix}-account-panel`} aria-labelledby={`${prefix}-account`} hidden={tab !== "account"}>
          <div className="my-profile-grid"><section className="panel detail-section"><h2>Thông tin tài khoản</h2>
            <dl className="details-list">
              <Detail icon="user" label="Tên đăng nhập" value={account.username} />
              <Detail icon="shield" label="Loại tài khoản" value={displayCode(account.accountType)} />
              <Detail icon="shield" label="Trạng thái tài khoản" value={<StatusBadge value={account.status} />} />
              <Detail icon="briefcase" label="Cấp quản lý" value={employee.managementLevel ? displayCode(employee.managementLevel) : "—"} />
              {account.lastLoginAt && <Detail icon="clock" label="Đăng nhập gần nhất" value={formatDateTime(account.lastLoginAt)} />}
            </dl><h3>Vai trò bổ sung</h3><RoleNames account={account} />
          </section><section className="panel detail-section"><h2>Bảo mật tài khoản</h2>
            <p>Quản lý mật khẩu đăng nhập của bạn.</p>
            <Link to="/change-password" className="button button-secondary">Đổi mật khẩu</Link>
          </section></div>
        </section>
      </>}
    {employee && editable && editing && <ContactEditor employee={employee} token={token} current={current}
      close={() => setEditing(false)} reload={reload}
      denied={() => { reload(); void refreshAccount().catch(() => undefined); }}
      saved={value => { setState({ kind: "ready", employee: value }); setEditing(false); setSaved(true); }} />}
  </div>;
}

function RoleNames({ account }: { account: Account }) {
  return account.roles.length ? <ul className="my-profile-roles">{account.roles.map(code => <li key={code}>{roleLabel(code)}</li>)}</ul>
    : <p className="muted">Không có vai trò bổ sung.</p>;
}
function AccountFacts({ account, employee }: { account: Account; employee: Employee }) {
  return <><dl className="my-profile-facts"><div><dt>Loại tài khoản</dt><dd>{displayCode(account.accountType)}</dd></div>
    <div><dt>Cấp quản lý</dt><dd>{employee.managementLevel ? displayCode(employee.managementLevel) : "—"}</dd></div>
    <div><dt>Vai trò bổ sung</dt><dd><RoleNames account={account} /></dd></div>
  </dl></>;
}

function ContactEditor({ employee, token, current, close, saved, reload, denied }: {
  employee: Employee; token?: string; current: () => boolean;
  close: () => void; saved: (value: Employee) => void; reload: () => void; denied: () => void;
}) {
  const [phone, setPhone] = useState(employee.phone);
  const [address, setAddress] = useState(employee.address);
  const [removeAvatar, setRemoveAvatar] = useState(false);
  const [pending, setPending] = useState(false);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [error, setError] = useState("");
  const [blocked, setBlocked] = useState(false);
  const busy = useRef(false);
  const requestRef = useRef<AbortController | null>(null);
  const phoneInput = useRef<HTMLInputElement>(null);
  const addressInput = useRef<HTMLTextAreaElement>(null);
  const prefix = useId();
  useEffect(() => () => requestRef.current?.abort(), []);
  function focusError(fields: Record<string, string>) {
    if (fields.phone) phoneInput.current?.focus(); else if (fields.address) addressInput.current?.focus();
  }
  function dismiss() {
    if (pending) return;
    if (blocked) reload(); else close();
  }
  async function submit(event: FormEvent) {
    event.preventDefault();
    if (busy.current || blocked || !current()) return;
    const invalid = contactErrors(phone, address); setErrors(invalid); setError("");
    if (Object.keys(invalid).length) { focusError(invalid); return; }
    busy.current = true; setPending(true);
    const controller = new AbortController(); requestRef.current = controller;
    try {
      const updated = await employeeApi.updateMe(contactPayload(employee, phone, address, removeAvatar), controller.signal, token);
      if (!current()) return;
      if (!updated) { denied(); return; }
      if (updated.id !== employee.id || !updated.profileVisible) {
        setBlocked(true); setError("Chưa xác minh được kết quả lưu. Hãy tải lại hồ sơ trước khi tiếp tục."); return;
      }
      saved(updated);
    } catch (reason) {
      if (!current() || controller.signal.aborted) return;
      const status = reason instanceof ApiRequestError ? reason.status : 0;
      const outcome = contactFailure(status);
      if (outcome === "denied") { denied(); return; }
      if (outcome === "conflict" || outcome === "uncertain") {
        setBlocked(true); setError(outcome === "conflict"
          ? "Hồ sơ đã được cập nhật ở nơi khác. Hãy tải lại và kiểm tra trước khi chỉnh sửa tiếp."
          : "Chưa xác định được kết quả lưu. Hãy tải lại hồ sơ và kiểm tra trước khi thử lại.");
      } else {
        const fields = reason instanceof ApiRequestError ? reason.fieldMessages : {};
        setErrors(fields); setError(errorMessage(reason)); focusError(fields);
      }
    } finally { busy.current = false; if (current()) setPending(false); }
  }
  return <Modal title="Chỉnh sửa liên hệ" description="Cập nhật thông tin liên hệ cá nhân của bạn."
    containerClassName="my-profile-modal" onClose={dismiss}>
    <form className="modal-form" onSubmit={submit} aria-busy={pending} noValidate>
      {error && <Alert>{error}</Alert>}
      <div className="my-profile-avatar-note"><div className="profile-avatar" aria-hidden="true">{initials(employee.fullName)}</div>
        <div><strong>Ảnh đại diện</strong><p className="muted">Chưa hỗ trợ tải ảnh mới tại đây.</p>
          {employee.avatarAssetId != null && <label className="my-profile-remove-avatar"><input type="checkbox" name="removeAvatar"
            checked={removeAvatar} onChange={event => setRemoveAvatar(event.currentTarget.checked)} disabled={pending || blocked} />Xóa ảnh đại diện hiện tại</label>}
        </div>
      </div>
      <label htmlFor={`${prefix}-phone`}>Số điện thoại cá nhân</label>
      <input ref={phoneInput} id={`${prefix}-phone`} name="phone" type="tel" autoComplete="tel" required maxLength={20}
        value={phone} onChange={event => setPhone(event.currentTarget.value)} disabled={pending || blocked}
        aria-invalid={!!errors.phone} aria-describedby={errors.phone ? `${prefix}-phone-error` : undefined} />
      {errors.phone && <p className="my-profile-field-error" id={`${prefix}-phone-error`}>{errors.phone}</p>}
      <label htmlFor={`${prefix}-address`}>Địa chỉ hiện tại</label>
      <textarea ref={addressInput} id={`${prefix}-address`} name="address" autoComplete="street-address" required maxLength={500}
        value={address} onChange={event => setAddress(event.currentTarget.value)} disabled={pending || blocked}
        aria-invalid={!!errors.address} aria-describedby={errors.address ? `${prefix}-address-error` : undefined} />
      {errors.address && <p className="my-profile-field-error" id={`${prefix}-address-error`}>{errors.address}</p>}
      <div className="modal-footer">
        <button type="button" data-cancel className="button button-secondary" onClick={dismiss} disabled={pending}>Hủy</button>
        {blocked ? <button type="button" className="button button-primary" onClick={reload}>Tải lại hồ sơ</button>
          : <button className="button button-primary" disabled={pending}>{pending ? "Đang lưu…" : "Lưu thay đổi"}</button>}
      </div>
    </form>
  </Modal>;
}
