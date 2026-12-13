import { vi } from "../locale/vi.ts";
import { useEffect, useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { employeeApi } from "../api/peoplebase";
import { errorMessage } from "../api/client";
import {
  Alert,
  EmptyState,
  LoadingState,
  PageHeader,
  StatusBadge,
} from "../components/Common";
import { useAuth } from "../context/AuthContext";
import { canOpenRoute } from "../routes/permissions";
import { Icon } from "../components/Icon";
import type { EmployeeDirectory, EmployeeStatus, ManagementLevel } from "../types";
import { formatNumber, initials, titleCase } from "../utils/format";
import { employeeStatuses } from "../utils/employee";
import "./Employee.css";

const defaults = { search: "", status: "" as EmployeeStatus | "", employeeTypeCode: "",
  managementLevel: "" as ManagementLevel | "", page: 0 };

export function EmployeesPage() {
  const { account } = useAuth();
  const [params, setParams] = useSearchParams();
  const departmentId = params.get("departmentId") || "";
  const teamId = params.get("teamId") || "";
  const invalid = [departmentId, teamId].some(id => id && (!/^[1-9]\d*$/.test(id) || !Number.isSafeInteger(Number(id))));
  const [filters, setFilters] = useState(defaults);
  const [retry, setRetry] = useState(0);
  const { search, status, employeeTypeCode, managementLevel, page } = filters;
  const actor = JSON.stringify([account?.accountId, account?.grants]);
  const key = JSON.stringify([filters, departmentId, teamId, actor, retry]);
  const [result, setResult] = useState<{ key: string; actor: string; data?: EmployeeDirectory; error?: string }>();
  const current = result?.key === key ? result : undefined;
  const data = current?.data;
  // Keep only the same actor's options stable while a new filter request is in flight.
  const options = !invalid && result?.actor === actor ? result.data : undefined;
  const error = invalid ? "Bộ lọc phòng ban hoặc nhóm không hợp lệ." : current?.error;
  const filtered = Boolean(search || departmentId || teamId || status || employeeTypeCode || managementLevel);

  useEffect(() => {
    if (invalid) return;
    let live = true;
    const timer = window.setTimeout(() => {
      employeeApi.list({ departmentId: Number(departmentId) || undefined, teamId: Number(teamId) || undefined,
        search: search.trim(), status: status || undefined, employeeTypeCode,
        managementLevel: managementLevel || undefined, page })
        .then(data => {
          if (!live) return;
          if (!data.counts || !data.units || !data.types || !data.levels) {
            setResult({ key, actor, error: "Phiên bản API chưa hỗ trợ danh sách nhân viên này." });
            return;
          }
          setResult({ key, actor, data });
        })
        .catch((cause: unknown) => { if (live) setResult({ key, actor, error: errorMessage(cause) }); });
    }, search ? 250 : 0);
    return () => { live = false; window.clearTimeout(timer); };
  }, [invalid, key, actor, departmentId, teamId, search, status, employeeTypeCode, managementLevel, page]);

  function change(next: Partial<typeof filters>) {
    setFilters({ ...filters, page: 0, ...next });
  }

  function unit(field: string, value: string) {
    const next = new URLSearchParams(params);
    if (field === "departmentId") next.delete("teamId");
    if (value) next.set(field, value); else next.delete(field);
    setParams(next, { replace: true });
    change({});
  }

  const departments = new Map(options?.units.map(item => [item.departmentId, item.departmentName]));
  const teams = options?.units.filter(item => item.teamId && (!departmentId || item.departmentId === Number(departmentId)));
  const total = employeeStatuses.reduce((sum, value) => sum + (options?.counts[value] ?? 0), 0);
  const canAdd = canOpenRoute(account?.grants, "addEmployee");
  return (
    <div className="page employee-directory">
      <PageHeader title={vi.people.employees} description="Tra cứu hồ sơ và thông tin công việc trong phạm vi bạn được phép xem."
        action={canAdd && <Link to="/employees/new" className="button button-primary">
          <Icon name="plus" /> {vi.people.addEmployee}
        </Link>} />
      <div className="employee-stats" aria-label="Thống kê theo trạng thái">
        <div className="panel">Tổng số nhân viên<strong>{options ? formatNumber(total) : "—"}</strong></div>
        {employeeStatuses.map(value => <div className="panel" key={value}>
          {titleCase(value)}<strong>{options ? formatNumber(options.counts[value] ?? 0) : "—"}</strong>
        </div>)}
      </div>
      <p className="muted">Thống kê theo phạm vi được xem, trước khi tìm kiếm và lọc.</p>
      <section className="panel list-panel">
        <div className="employee-filters">
          <div className="search-box">
            <Icon name="search" />
            <input type="search" autoComplete="off" maxLength={150} aria-label="Tìm nhân viên"
              placeholder="Tìm theo tên, mã, email công ty…" value={search} onChange={e => change({ search: e.target.value })} />
          </div>
          <button className="button button-secondary" disabled={!filtered}
            onClick={() => { setParams({}, { replace: true }); setFilters(defaults); }}>{vi.common.clearFilters}</button>
          <select aria-label="Lọc theo phòng ban" value={departmentId} onChange={e => unit("departmentId", e.target.value)}>
            <option value="">{vi.people.allDepartments}</option>
            {departmentId && !departments.has(Number(departmentId)) && <option value={departmentId}>Phòng ban đã chọn</option>}
            {Array.from(departments, ([id, name]) => <option key={id} value={id}>{name}</option>)}
          </select>
          <select aria-label="Lọc theo nhóm" value={teamId} onChange={e => unit("teamId", e.target.value)}>
            <option value="">Tất cả nhóm</option>
            {teamId && !teams?.some(t => t.teamId === Number(teamId)) && <option value={teamId}>Nhóm đã chọn</option>}
            {teams?.map(t => <option key={t.teamId} value={t.teamId ?? ""}>{t.teamName}</option>)}
          </select>
          <select aria-label="Lọc theo trạng thái" value={status} onChange={e => change({ status: e.target.value as EmployeeStatus | "" })}>
            <option value="">{vi.common.allStatuses}</option>
            {employeeStatuses.map(value => <option key={value} value={value}>{titleCase(value)}</option>)}
          </select>
          <select aria-label="Lọc theo loại nhân viên" value={employeeTypeCode} onChange={e => change({ employeeTypeCode: e.target.value })}>
            <option value="">Tất cả loại nhân viên</option>
            {options?.types.map(t => <option key={t.code} value={t.code}>{t.name}</option>)}
          </select>
          <select aria-label="Lọc theo cấp quản lý" value={managementLevel}
            onChange={e => change({ managementLevel: e.target.value as ManagementLevel | "" })}>
            <option value="">Tất cả cấp quản lý</option>
            {options?.levels.map(level => <option key={level} value={level}>{titleCase(level)}</option>)}
          </select>
          {teamId && <button className="text-button" onClick={() => unit("teamId", "")}>Xóa bộ lọc nhóm</button>}
        </div>
        {error ? <Alert>{error} {!invalid && <button className="text-button" onClick={() => setRetry(retry + 1)}>{vi.common.retry}</button>}</Alert>
          : !data ? <LoadingState label="Đang tải nhân viên…" /> : <>
          <div className="list-summary" aria-live="polite"><strong>{formatNumber(data.total)} nhân viên</strong></div>
          {!data.items.length ? <EmptyState icon="employees" title="Không tìm thấy nhân viên"
            description={filtered ? "Thử thay đổi từ khóa hoặc bộ lọc." : "Chưa có nhân viên trong phạm vi bạn được xem."} />
            : <div className="table-wrap">
              <table className="employee-table">
                <thead><tr>
                  <th>{vi.people.employees}</th><th>{vi.people.employeeCode}</th><th>Phòng ban / Nhóm</th>
                  <th>{vi.people.positions}</th><th>{vi.people.managementLevel}</th><th>{vi.people.employeeType}</th>
                  <th>{vi.common.status}</th><th className="align-right">{vi.common.action}</th>
                </tr></thead>
                <tbody>{data.items.map(item => <tr key={item.id}>
                  <td><Link to={`/employees/${item.id}`} className="person-cell" title={item.companyEmail}>
                    <span className="avatar avatar-table">{initials(item.fullName)}</span>
                    <span><strong>{item.fullName}</strong><small>{item.companyEmail}</small></span>
                  </Link></td>
                  <td data-label={vi.people.employeeCode}>{item.employeeCode}</td>
                  <td data-label="Phòng ban / Nhóm"><strong>{item.departmentName ?? "—"}</strong><small>{item.teamName ?? "—"}</small></td>
                  <td data-label={vi.people.positions}>{item.positionName ?? "—"}</td><td data-label={vi.people.managementLevel}>{item.managementLevel ? titleCase(item.managementLevel) : "—"}</td>
                  <td data-label={vi.people.employeeType}>{item.employeeTypeName}</td><td data-label={vi.common.status}><StatusBadge value={item.status} /></td>
                  <td><div className="row-actions">
                    <Link className="button button-ghost button-small" to={`/employees/${item.id}`}>{vi.common.view}</Link>
                    {item.canEdit && canOpenRoute(account?.grants, "editEmployee") &&
                      <Link className="icon-button table-action" to={`/employees/${item.id}/edit`} aria-label={`Chỉnh sửa ${item.fullName}`}>
                        <Icon name="edit" />
                      </Link>}
                  </div></td>
                </tr>)}</tbody>
              </table>
            </div>}
          {(page > 0 || data.total > data.size) && <div className="list-summary">
            <button className="button button-secondary" disabled={!page} onClick={() => change({ page: page - 1 })}>{vi.common.previous}</button>
            <span>Trang {page + 1} trên {Math.max(1, Math.ceil(data.total / data.size))}</span>
            <button className="button button-secondary" disabled={(page + 1) * data.size >= data.total}
              onClick={() => change({ page: page + 1 })}>{vi.common.next}</button>
          </div>}
        </>}
      </section>
    </div>
  );
}
