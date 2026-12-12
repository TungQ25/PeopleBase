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
import { formatDate, initials, titleCase } from "../utils/format";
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
      if (invalidUnitFilter) {setError("Invalid organization filter."); setEmployees([]); setTotal(0); setLoading(false); return;}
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
        eyebrow="People directory"
        title="Employees"
        description="Manage employee profiles, reporting lines, and employment status."
        action={canOpenRoute(account?.grants, "addEmployee") &&
          <Link to="/employees/new" className="button button-primary">
            <Icon name="plus" /> Add employee
          </Link>
        }
      />
      {error && <Alert onClose={() => setError("")}>{error}</Alert>}
      {teamId && !invalidUnitFilter && <Alert type="info">Team filter applied. <button className="text-button" onClick={() => {
        setLoading(true); setError(""); setPage(0);
        setUnitParams(previous => {const next = new URLSearchParams(previous); next.delete("teamId"); return next;}, {replace: true});
      }}>Clear team filter</button></Alert>}
      <section className="panel list-panel">
        <div className="list-toolbar">
          <div className="search-box search-wide">
            <Icon name="search" />
            <input
              value={search}
              onChange={(event) => { setPage(0); setLoading(true); setError(""); setSearch(event.target.value); }}
              placeholder="Search by name, code, email…"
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
            aria-label="Filter by department"
          >
            <option value="">All departments</option>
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
            aria-label="Filter by status"
          >
            <option value="">All statuses</option>
            {employeeStatuses.map((value) => (
              <option value={value} key={value}>
                {titleCase(value)}
              </option>
            ))}
          </select>
        </div>
        <div className="list-summary">
          <span>
            <strong>{total}</strong> employee
            {total === 1 ? "" : "s"}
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
              Clear filters
            </button>
          )}
        </div>
        {loading ? (
          <LoadingState label="Loading employees…" />
        ) : employees.length === 0 ? (
          <EmptyState
            icon="employees"
            title="No employees found"
            description={
              search || departmentId || teamId || status
                ? "Try changing your search or filters."
                : "Add your first employee to start building the directory."
            }
          />
        ) : (
          <div className="table-wrap">
            <table className="employee-table">
              <thead>
                <tr>
                  <th>Employee</th>
                  <th>Department</th>
                  <th>Position</th>
                  <th>Manager</th>
                  <th>Joined</th>
                  <th>Status</th>
                  <th className="align-right">Actions</th>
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
                        <span className="muted">No manager</span>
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
                          View
                        </Link>
                        <Link
                          className="icon-button table-action"
                          to={`/employees/${employee.id}/edit`}
                          aria-label={`Edit ${employee.fullName}`}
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
          <button className="button button-secondary" disabled={loading || page === 0} onClick={() => { setLoading(true); setPage(page - 1); }}>Previous</button>
          <span>Page {page + 1} of {Math.ceil(total / 25)}</span>
          <button className="button button-secondary" disabled={loading || (page + 1) * 25 >= total} onClick={() => { setLoading(true); setPage(page + 1); }}>Next</button>
        </div>}
      </section>

    </div>
  );
}
