import { roleLabel } from "../locale/labels.ts";
import { permissionLabel } from "../locale/permissions.ts";
import { vi } from "../locale/vi.ts";
import { useEffect, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { accountApi, accessApi } from "../api/peoplebase";
import { ApiRequestError, errorMessage } from "../api/client";
import { Alert, LoadingState, PageHeader, StatusBadge } from "../components/Common";
import { AccountLifecycleDialog } from "../components/AccountLifecycleDialog";
import { ManageAccountRolesDialog } from "../components/ManageAccountRolesDialog";
import { ResendActivationDialog } from "../components/ResendActivationDialog";
import { AdminResetPasswordDialog } from "../components/AdminResetPasswordDialog";
import { accountOperations } from "../utils/accountLifecycle";
import type { Account, AccountDetail, AccountLifecycleAction, RoleGrant } from "../types";
import { useAuth } from "../context/AuthContext";
import { formatDateTime, titleCase } from "../utils/format";
import "./AccountDetailPage.css";

export function AccountDetailPage() {
  const { id = "" } = useParams();
  const { account: actor, can } = useAuth();
  const [operation, setOperation] = useState<{ account: Account; action: AccountLifecycleAction }>();
  const [notice, setNotice] = useState("");
  const [rolesAccount, setRolesAccount] = useState<Account>();
  const [activation, setActivation] = useState<Account>();
  const [resetAccount, setResetAccount] = useState<Account>();
  const accountId = Number(id);
  const validId = /^[1-9]\d*$/.test(id) && Number.isSafeInteger(accountId);
  const [revision, setRevision] = useState(0);
  const key = JSON.stringify([id, revision, actor?.accountId, actor?.grants]);
  const [result, setResult] = useState<{ key: string; detail?: AccountDetail; error?: string; status?: number }>();
  const [grantResult, setGrantResult] = useState<{ key: string; grants?: RoleGrant[]; error?: string }>();

  useEffect(() => {
    if (!validId) return;
    let active = true;
    accountApi.detail(accountId)
      .then((detail) => { if (active) setResult({ key, detail }); })
      .catch((failure: unknown) => {
        if (active) setResult({ key, error: errorMessage(failure), status: failure instanceof ApiRequestError ? failure.status : undefined });
      });
    return () => { active = false; };
  }, [accountId, validId, key]);

  const current = result?.key === key ? result : undefined;
  const detail = current?.detail;
  const account = detail?.account;
  const employee = detail?.employee;
  const missing = !validId || current?.status === 404;
  const forbidden = current?.status === 403;
  const currentGrants = grantResult?.key === key ? grantResult : undefined;

  useEffect(() => {
    if (!account || account.employeeId === null) return;
    let active = true;
    accessApi.grants(account.accountId)
      .then((grants) => { if (active) setGrantResult({ key, grants }); })
      .catch((failure: unknown) => { if (active) setGrantResult({ key, error: errorMessage(failure) }); });
    return () => { active = false; };
  }, [account, key]);

  return <div className="page account-detail-page">
    <p className="page-description">Quản lý tài khoản / Chi tiết tài khoản</p>
    <PageHeader title="Chi tiết tài khoản" description="Xem thông tin tài khoản và quyền truy cập."
      action={<Link className="button button-secondary" to="/accounts">Quay lại danh sách tài khoản</Link>} />
    {notice && <Alert type="success">{notice}</Alert>}
    {missing ? <Alert>Không tìm thấy tài khoản.</Alert> : forbidden ? <Alert>Bạn không có quyền xem tài khoản này.</Alert>
      : current?.error ? <div><Alert>{current.error}</Alert><button className="button button-secondary" onClick={() => setRevision((value) => value + 1)}>{vi.common.retry}</button></div>
      : !account ? <LoadingState label="Đang tải tài khoản…" /> : <>
        <section className="panel detail-section account-detail-identity">
          <div className="account-detail-heading"><div><h2>{account.fullName || account.username}</h2><p>{account.username}{account.employeeCode && ` · ${account.employeeCode}`}</p></div><StatusBadge value={account.status} /></div>
          <div className="row-actions" aria-label="Thao tác với tài khoản">{accountOperations.filter(({ action, permission }) => action !== "REVOKE_SESSIONS" && account.lifecycleActions.includes(action) && can(permission))
              .map(({ action, label }) => <button key={action} className="button button-small" onClick={() => { setNotice(""); setOperation({ account, action }); }}>{label}</button>)}
              {account.employeeId !== null && <button className="button button-small" onClick={() => setRolesAccount(account)}>Quản lý vai trò</button>}
              {account.canResendActivation && can("account.resend_activation") && <button className="button button-small" onClick={() => setActivation(account)}>{vi.access.resendActivation}</button>}
              {account.canResetPassword && can("account.reset_password") && <button className="button button-small" onClick={() => setResetAccount(account)}>{vi.access.adminResetPassword}</button>}
          </div>
        </section>
        <div className="detail-grid">
          <section className="panel detail-section">
            <h2>Thông tin tài khoản</h2>
            <dl className="details-list">
              <div><dt>Mã tài khoản</dt><dd>{account.accountId}</dd></div>
              <div><dt>{vi.access.username}</dt><dd>{account.username}</dd></div>
              <div><dt>{vi.access.accountType}</dt><dd>{titleCase(account.accountType)}</dd></div>
              <div><dt>{vi.access.accountStatus}</dt><dd><StatusBadge value={account.status} /></dd></div>
              <div className="detail-wide"><dt>Lần đăng nhập gần nhất</dt><dd>{account.lastLoginAt ? formatDateTime(account.lastLoginAt) : "—"}</dd></div>
            </dl>
          </section>
          <section className="panel detail-section">
            <h2>Nhân viên liên kết</h2>
            {!employee ? <p>Chưa liên kết với nhân viên.</p> : <dl className="details-list">
              <div><dt>{vi.people.employeeCode}</dt><dd>{detail?.canViewEmployee ? <Link to={`/employees/${employee.employeeId}`}>{employee.employeeCode}</Link> : employee.employeeCode}</dd></div>
              <div><dt>Tên nhân viên</dt><dd>{employee.fullName}</dd></div>
              <div><dt>{vi.people.employeeStatus}</dt><dd><StatusBadge value={employee.employeeStatus} /></dd></div>
              <div><dt>Email công việc</dt><dd>{employee.workEmail}</dd></div>
              <div><dt>{vi.people.departments}</dt><dd>{employee.department?.name ?? "—"}</dd></div>
              <div><dt>{vi.people.managementLevel}</dt><dd>{employee.managementLevel ? titleCase(employee.managementLevel) : "—"}</dd></div>
            </dl>}
          </section>
        </div>
        <section className="panel detail-section account-detail-roles">
          <h2>Vai trò bổ sung đã cấp</h2>
          <p>{account.roles.length ? account.roles.map(code => roleLabel(code)).join(", ") : "Hiện chưa có vai trò bổ sung."}</p>
          {account.employeeId === null ? <p>Chưa cấp vai trò bổ sung.</p>
            : !currentGrants ? <LoadingState label="Đang tải vai trò đã cấp…" />
            : currentGrants.error ? <><Alert>{currentGrants.error}</Alert><button className="button button-secondary" onClick={() => setRevision((value) => value + 1)}>Tải lại vai trò đã cấp</button></>
            : !currentGrants.grants?.length ? <p>Chưa cấp vai trò bổ sung.</p>
            : <div className="table-wrap"><table className="employee-table">
              <thead><tr><th>{vi.access.roles}</th><th>{vi.access.defaultScope}</th><th>Hiệu lực từ</th><th>Hiệu lực đến</th><th>Lịch sử cấp vai trò</th></tr></thead>
              <tbody>{currentGrants.grants.map((grant) => <tr key={grant.id}>
                <td>{roleLabel(grant.role)}{!grant.roleActive && " (ngừng hoạt động)"}</td><td>{titleCase(grant.scope)}</td><td>{formatDateTime(grant.effectiveFrom)}</td>
                <td>{grant.effectiveTo ? formatDateTime(grant.effectiveTo) : "Không thời hạn"}</td><td>{grant.reason}<small className="table-secondary">Người cấp {grant.grantedBy}{grant.revokedBy && ` · Người thu hồi ${grant.revokedBy}`}</small></td>
              </tr>)}</tbody>
            </table></div>}
        </section>
        <section className="panel detail-section account-detail-permissions">
          <h2>Quyền có hiệu lực</h2>
          {detail?.effectivePermissions === null ? <p>Bạn không có quyền xem các quyền có hiệu lực.</p>
            : !detail?.effectivePermissions.length ? <p>Chưa có quyền có hiệu lực.</p>
            : <div className="table-wrap"><table className="employee-table">
              <thead><tr><th>{vi.access.permission}</th><th>Phạm vi</th><th>Nguồn cấp</th></tr></thead>
              <tbody>{detail.effectivePermissions.map((grant, index) => <tr key={`${grant.permission}:${grant.scope}:${grant.source}:${index}`}>
                <td>{permissionLabel(grant.permission)} <small>{grant.permission}</small></td><td>{titleCase(grant.scope)}</td><td>{titleCase(grant.source)}</td>
              </tr>)}</tbody>
            </table></div>}
        </section>
      </>}
    {operation && <AccountLifecycleDialog account={operation.account} action={operation.action} onClose={() => setOperation(undefined)}
      onInvalidate={() => setRevision(value => value + 1)} onSuccess={message => { setOperation(undefined); setNotice(message); setRevision(value => value + 1); }} />}
    {rolesAccount && <ManageAccountRolesDialog account={rolesAccount} onClose={() => setRolesAccount(undefined)} onChanged={() => setRevision(value => value + 1)} />}
    {activation && <ResendActivationDialog account={activation} onClose={() => setActivation(undefined)} onChanged={() => setRevision(value => value + 1)} />}
    {resetAccount && <AdminResetPasswordDialog account={resetAccount} onClose={() => setResetAccount(undefined)} onChanged={() => setRevision(value => value + 1)} />}
  </div>;
}
