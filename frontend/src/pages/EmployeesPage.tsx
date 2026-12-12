import { vi } from "../locale/vi.ts";
import { useEffect, useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { departmentApi, employeeApi } from "../api/peoplebase";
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
import type {
  Department,
  Employee,
  EmployeeStatus,
} from "../types";
import { formatNumber, formatDate, initials, titleCase } from "../utils/format";
import { employeeStatuses } from "../utils/employee";

export function EmployeesPage() {
  const { account } = useAuth();
  const [unitParams, setUnitParams] = useSearchParams();
  const [page, setPage] = useState(0);
  const [total, setTotal] = useState(0);
  const [employees, setEmployees] = useState<Employee[]>([]);
  const [departments, setDepartments] = useState<Department[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [search, setSearch] = useState("");
  const departmentId = unitParams.get("departmentId") || "";
  const teamId = unitParams.get("teamId") || "";
  const invalidUnitFilter = [departmentId, teamId].some(value => value &&
    (!/^[1-9]\d*$/.test(value) || !Number.isSafeInteger(Number(value))));
  function setDepartmentId(value: string) {
    setUnitParams(previous => {
      const next = new URLSearchParams(previous);
      if (value) next.set("departmentId", value); else next.delete("departmentId");
      next.delete("teamId");
      return next;
    }, { replace: true });
  }
  const [status, setStatus] = useState<EmployeeStatus | "">("");
  const showDepartmentFilter = canOpenRoute(account?.grants, "departments");
  const selectedDepartment = showDepartmentFilter && departmentId ? Number(departmentId) : undefined;
  const selectedTeam = teamId ? Number(teamId) : undefined;
  useEffect(() => {
    let live = true;
    const timer = window.setTimeout(() => {
      if (invalidUnitFilter) {setError("Bộ lọc cơ cấu tổ chức không hợp lệ."); setEmployees([]); setTotal(0); setLoading(false); return;}
      employeeApi.list({ departmentId: selectedDepartment, teamId: selectedTeam, status: status || undefined, search, page })
        .then((result) => { if (live) { setEmployees(result.items); setTotal(result.total); } })
        .catch((failure) => { if (live) setError(errorMessage(failure)); })
        .finally(() => { if (live) setLoading(false); });
    }, 180);
    return () => { live = false; window.clearTimeout(timer); };
  }, [selectedDepartment, selectedTeam, invalidUnitFilter, status, search, page]);
  useEffect(() => {
    if (!showDepartmentFilter) return;
    let live = true;
    departmentApi
      .list()
      .then((items) => { if (live) setDepartments(items); })
      .catch((requestError: unknown) => { if (live) setError(errorMessage(requestError)); });
    return () => { live = false; };
  }, [showDepartmentFilter]);


  return (
    <div className="page">
      <PageHeader
        eyebrow="Danh sách nhân viên"
        title={vi.people.employees}
        description="Quản lý hồ sơ nhân viên, quan hệ báo cáo và trạng thái làm việc."
        action={canOpenRoute(account?.grants, "addEmployee") &&
          <Link to="/employees/new" className="button button-primary">
            <Icon name="plus" /> {vi.people.addEmployee}
          </Link>
        }
      />
      {error && <Alert onClose={() => setError("")}>{error}</Alert>}
      {teamId && !invalidUnitFilter && <Alert type="info">Đang lọc theo nhóm. <button className="text-button" onClick={() => {
        setLoading(true); setError(""); setPage(0);
        setUnitParams(previous => {const next = new URLSearchParams(previous); next.delete("teamId"); return next;}, {replace: true});
      }}>Xóa bộ lọc nhóm</button></Alert>}
      <section className="panel list-panel">
        <div className="list-toolbar">
          <div className="search-box search-wide">
            <Icon name="search" />
            <input
              value={search}
              onChange={(event) => { setPage(0); setLoading(true); setError(""); setSearch(event.target.value); }}
              placeholder="Tìm theo tên, mã, email…"
            />
          </div>
          {showDepartmentFilter && <select
            value={departmentId}
            onChange={(event) => {
              setLoading(true);
              setPage(0);
              setError("");
              setDepartmentId(event.target.value);
            }}
            aria-label="Lọc theo phòng ban"
          >
            <option value="">{vi.people.allDepartments}</option>
            {departments.map((department) => (
              <option value={department.id} key={department.id}>
                {department.name}
              </option>
            ))}
          </select>}
          <select
            value={status}
            onChange={(event) => {
              setLoading(true);
              setPage(0);
              setError("");
              setStatus(event.target.value as EmployeeStatus | "");
            }}
            aria-label="Lọc theo trạng thái"
          >
            <option value="">{vi.common.allStatuses}</option>
            {employeeStatuses.map((value) => (
              <option value={value} key={value}>
                {titleCase(value)}
              </option>
            ))}
          </select>
        </div>
        <div className="list-summary">
          <span>
            <strong>{formatNumber(total)}</strong> nhân viên
          </span>
          {(search || departmentId || teamId || status) && (
            <button
              className="text-button"
              onClick={() => {
                setLoading(true);
                setPage(0);
                setSearch("");
                setDepartmentId("");
                setStatus("");
              }}
            >
              {vi.common.clearFilters}
            </button>
          )}
        </div>
        {loading ? (
          <LoadingState label="Đang tải nhân viên…" />
        ) : employees.length === 0 ? (
          <EmptyState
            icon="employees"
            title="Không tìm thấy nhân viên"
            description={
              search || departmentId || teamId || status
                ? "Thử thay đổi từ khóa hoặc bộ lọc."
                : "Thêm nhân viên đầu tiên để bắt đầu lập danh sách."
            }
          />
        ) : (
          <div className="table-wrap">
            <table className="employee-table">
              <thead>
                <tr>
                  <th>{vi.people.employees}</th>
                  <th>{vi.people.departments}</th>
                  <th>{vi.people.positions}</th>
                  <th>{vi.people.manager}</th>
                  <th>Ngày nhận việc</th>
                  <th>{vi.common.status}</th>
                  <th className="align-right">{vi.common.action}</th>
                </tr>
              </thead>
              <tbody>
                {employees.map((employee) => (
                  <tr key={employee.id}>
                    <td>
                      <Link
                        to={`/employees/${employee.id}`}
                        className="person-cell"
                      >
                        <span className="avatar avatar-table">
                          {initials(employee.fullName)}
                        </span>
                        <span>
                          <strong>{employee.fullName}</strong>
                          <small>
                            {employee.employeeCode}
                            {employee.companyEmail
                              ? ` · ${employee.companyEmail}`
                              : ""}
                          </small>
                        </span>
                      </Link>
                    </td>
                    <td>
                      <span className="table-primary">
                        {employee.departmentName}
                      </span>
                      <small className="table-secondary">
                        {employee.departmentCode}
                      </small>
                    </td>
                    <td>{employee.positionName}</td>
                    <td>
                      {employee.managerFullName ? (
                        <span className="manager-cell">
                          <span className="avatar avatar-mini">
                            {initials(employee.managerFullName)}
                          </span>
                          {employee.managerFullName}
                        </span>
                      ) : (
                        <span className="muted">{vi.people.noManager}</span>
                      )}
                    </td>
                    <td>{formatDate(employee.actualJoinDate)}</td>
                    <td>
                      <StatusBadge value={employee.status} />
                    </td>
                    <td className="align-right">
                      <div className="row-actions">
                        <Link
                          className="button button-ghost button-small"
                          to={`/employees/${employee.id}`}
                        >
                          {vi.common.view}
                        </Link>
                        <Link
                          className="icon-button table-action"
                          to={`/employees/${employee.id}/edit`}
                          aria-label={`Chỉnh sửa ${employee.fullName}`}
                        >
                          <Icon name="edit" />
                        </Link>
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {total > 25 && <div className="list-summary">
          <button className="button button-secondary" disabled={loading || page === 0} onClick={() => { setLoading(true); setPage(page - 1); }}>{vi.common.previous}</button>
          <span>Trang {page + 1} trên {Math.ceil(total / 25)}</span>
          <button className="button button-secondary" disabled={loading || (page + 1) * 25 >= total} onClick={() => { setLoading(true); setPage(page + 1); }}>{vi.common.next}</button>
        </div>}
      </section>

    </div>
  );
}
