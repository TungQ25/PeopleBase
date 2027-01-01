import { roleLabel } from "../locale/labels.ts";
import { vi } from "../locale/vi.ts";
import { useEffect, useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { dashboardAccountStatus } from "../dashboard/adminMetrics";
import { accountApi } from "../api/peoplebase";
import { ApiRequestError, errorMessage } from "../api/client";
import { Alert, EmptyState, LoadingState, PageHeader, StatusBadge } from "../components/Common";
import { useAuth } from "../context/AuthContext";
import { ManageAccountRolesDialog } from "../components/ManageAccountRolesDialog";
import { ResendActivationDialog } from "../components/ResendActivationDialog";
import { AdminResetPasswordDialog } from "../components/AdminResetPasswordDialog";
import { AccountLifecycleDialog } from "../components/AccountLifecycleDialog";
import { accountOperations } from "../utils/accountLifecycle";
import type { Account, AccountDirectory, AccountDirectoryQuery, AccountLifecycleAction } from "../types";
import { formatNumber, titleCase } from "../utils/format";
import "./AccountsPage.css";

export function AccountsPage() {
  const { account: current, can } = useAuth();
  const [params] = useSearchParams(); const statusFilter = dashboardAccountStatus(params.get("status"));
  const invalidFilter = statusFilter === null;
  const [query, setQuery] = useState<AccountDirectoryQuery>({ page: 0, size: 20, status: statusFilter ?? undefined });
  const [revision, setRevision] = useState(0);
  const key = JSON.stringify([query, revision, current?.accountId, current?.grants]);
  const [result, setResult] = useState<{ key: string; data?: AccountDirectory; error?: string; status?: number }>();
  const directory = result?.key === key ? result.data : undefined;
  const directoryError = result?.key === key ? result.error : undefined;
  const forbidden = result?.key === key && result.status === 403;
  const search = query.search ?? "";
  const [notice, setNotice] = useState("");
  const [operation, setOperation] = useState<{ account: Account; action: AccountLifecycleAction }>();
  const [selected, setSelected] = useState<Account>();
  const [activation, setActivation] = useState<Account>();
  const [resetAccount, setResetAccount] = useState<Account>();
  useEffect(() => {
    if (invalidFilter) return;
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
  }, [key, query, invalidFilter]);

  function filter(values: Partial<AccountDirectoryQuery>) { setQuery((previous) => ({ ...previous, ...values, page: 0 })); }
  function reload() { setRevision((value) => value + 1); }

  const visible = directory?.items;
  const filtered = !!(search || query.accountType || query.status || query.managementLevel || query.role || query.departmentId);

  if (invalidFilter) return <Alert>Bộ lọc trạng thái tài khoản không hợp lệ. <Link to="/accounts">Mở lại danh sách tài khoản</Link></Alert>;

  return (
    <div className="page accounts-page">
      <PageHeader title={vi.access.accounts} description="Xem tài khoản nhân viên và quyền truy cập." />
      {directory?.summary && <div className="account-summary" aria-label="Tổng quan tài khoản">
        {([['Tổng số tài khoản', 'total'], [vi.common.active, 'active'], [vi.access.pendingActivation, 'pendingActivation'], [vi.access.locked, 'locked'], [vi.access.disabled, 'disabled']] as const)
          .map(([label, field]) => <section className="panel" key={field}><span>{label}</span><strong>{formatNumber(directory.summary[field])}</strong></section>)}
      </div>}
      {notice && !selected && <Alert type="info">{notice}</Alert>}
      <section className="panel list-panel">
        <div className="account-directory-heading"><h2>Danh sách tài khoản</h2></div>
        <div className="list-toolbar account-search">
          <label><span>{vi.common.search}</span><input aria-label="Tìm kiếm tài khoản" value={search} maxLength={200} onChange={(event) => filter({ search: event.target.value })} placeholder="Tên đăng nhập, tên hoặc mã nhân viên" /></label>
          <button className="button button-secondary" disabled={!filtered} onClick={() => setQuery({ page: 0, size: query.size })}>{vi.common.clearFilters}</button>
        </div>
        <div className="list-toolbar account-filters">
          <label><span>{vi.access.accountType}</span><select aria-label="Lọc theo loại tài khoản" value={query.accountType ?? ""} onChange={(event) => filter({ accountType: event.target.value as AccountDirectoryQuery['accountType'] })}>
            <option value="">Tất cả loại tài khoản</option><option value="SYSTEM_OWNER">{vi.access.systemOwner}</option><option value="MEMBER">{vi.access.member}</option>
          </select></label>
          <label><span>{vi.common.status}</span><select aria-label="Lọc theo trạng thái tài khoản" value={query.status ?? ""} onChange={(event) => filter({ status: event.target.value as AccountDirectoryQuery['status'] })}>
            <option value="">{vi.common.allStatuses}</option>{['ACTIVE', 'PENDING_ACTIVATION', 'LOCKED', 'DISABLED'].map((status) => <option key={status} value={status}>{titleCase(status)}</option>)}
          </select></label>
          <label><span>{vi.people.managementLevel}</span><select aria-label="Lọc theo cấp quản lý" value={query.managementLevel ?? ""} onChange={(event) => filter({ managementLevel: event.target.value as AccountDirectoryQuery['managementLevel'] })}>
            <option value="">Tất cả cấp quản lý</option>{['EMPLOYEE', 'TEAM_MANAGER', 'DEPARTMENT_MANAGER', 'CEO'].map((level) => <option key={level} value={level}>{titleCase(level)}</option>)}
          </select></label>
          <label><span>{vi.access.roles}</span><select aria-label="Lọc theo vai trò" value={query.role ?? ""} onChange={(event) => filter({ role: event.target.value })}>
            <option value="">Tất cả vai trò</option>{query.role && !directory?.filters.roles.includes(query.role) && <option value={query.role}>{roleLabel(query.role)}</option>}
            {directory?.filters.roles.map((role) => <option key={role} value={role}>{roleLabel(role)}</option>)}
          </select></label>
          <label><span>{vi.people.departments}</span><select aria-label="Lọc theo phòng ban" value={query.departmentId ?? ""} onChange={(event) => filter({ departmentId: event.target.value })}>
            <option value="">{vi.people.allDepartments}</option>{query.departmentId && !directory?.filters.departments.some((department) => String(department.id) === query.departmentId) && <option value={query.departmentId}>Phòng ban đã chọn</option>}
            {directory?.filters.departments.map((department) => <option key={department.id} value={department.id}>{department.name}</option>)}
          </select></label>
        </div>
        {directoryError ? <div className="account-directory-error"><Alert>{forbidden ? "Bạn không có quyền xem tài khoản." : directoryError}</Alert><button className="button button-secondary" onClick={reload}>{vi.common.retry}</button></div>
          : !directory ? <LoadingState label="Đang tải tài khoản…" />
          : visible?.length === 0 ? <EmptyState title="Không tìm thấy tài khoản" description={filtered ? "Thử thay đổi từ khóa hoặc bộ lọc." : "Chưa có tài khoản nào để xem."} />
          : <div className="table-wrap"><table className="employee-table account-table">
          <thead><tr><th>Tài khoản / Nhân viên</th><th>Loại</th><th>{vi.people.managementLevel}</th><th>{vi.access.roles}</th><th>{vi.common.status}</th><th>{vi.common.action}</th></tr></thead>
          <tbody>{visible?.map((item) => (
            <tr key={item.accountId}>
              <td><strong>{item.fullName || item.username}</strong>{item.fullName && <small className="table-secondary">{item.username}</small>}<small className="table-secondary">{item.employeeCode ?? "Chưa liên kết nhân viên"}</small></td><td>{titleCase(item.accountType)}</td>
              <td>{item.managementLevel ? titleCase(item.managementLevel) : "—"}</td><td>{item.roles.map(code => roleLabel(code)).join(", ") || "—"}</td><td><StatusBadge value={item.status} /></td>
              <td><div className="row-actions">
                <Link className="button button-small" to={`/accounts/${item.accountId}`}>{vi.common.view}</Link>
                {item.accountType === "MEMBER" &&
                  <button className="button button-small" onClick={() => setSelected(item)}>Quản lý vai trò</button>}
                {item.canResendActivation && can("account.resend_activation") && <button className="button button-small" onClick={() => setActivation(item)}>{vi.access.resendActivation}</button>}
                {item.canResetPassword && can("account.reset_password") && <button className="button button-small" onClick={() => setResetAccount(item)}>{vi.access.adminResetPassword}</button>}
                {accountOperations.filter(({ action, permission }) => item.lifecycleActions.includes(action) && can(permission))
                  .map(({ action, label }) => <button key={action} className="button button-small"
                    onClick={() => { setNotice(""); setOperation({ account: item, action }); }}>{label}</button>)}
              </div></td>
            </tr>
          ))}</tbody>
        </table></div>}
        {directory && <div className="pagination account-pagination">
          <span aria-live="polite">{formatNumber(directory.total)} tài khoản · Trang {directory.page + 1} trên {Math.max(1, Math.ceil(directory.total / directory.size))}</span>
          <label>Số dòng mỗi trang <select aria-label="Số dòng mỗi trang" value={query.size} onChange={(event) => filter({ size: Number(event.target.value) })}>{[10, 20, 50, 100].map((size) => <option key={size}>{size}</option>)}</select></label>
          <div className="row-actions"><button className="button button-small" disabled={query.page === 0} onClick={() => setQuery({ ...query, page: query.page - 1 })}>{vi.common.previous}</button>
            <button className="button button-small" disabled={(query.page + 1) * query.size >= directory.total} onClick={() => setQuery({ ...query, page: query.page + 1 })}>{vi.common.next}</button></div>
        </div>}
      </section>
      {operation && <AccountLifecycleDialog account={operation.account} action={operation.action} onClose={() => setOperation(undefined)} onInvalidate={reload}
        onSuccess={(message) => { setOperation(undefined); setNotice(message); reload(); }} />}
      {selected && <ManageAccountRolesDialog account={selected} onClose={() => setSelected(undefined)} onChanged={reload} />}
      {activation && <ResendActivationDialog account={activation} onClose={() => setActivation(undefined)} onChanged={reload} />}
      {resetAccount && <AdminResetPasswordDialog account={resetAccount} onClose={() => setResetAccount(undefined)} onChanged={reload} />}
    </div>
  );
}
