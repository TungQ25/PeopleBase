import { useState } from "react";
import { Link } from "react-router-dom";
import { formatDateTime } from "../utils/format";
import "../pages/Employee.css";
import { roleLabel } from "../locale/labels.ts";
import { vi } from "../locale/vi.ts";
import type { ReactNode } from "react";
import type { Employee } from "../types";
import { formatDate, initials, titleCase } from "../utils/format";
import { Icon } from "./Icon";
import { StatusBadge } from "./Common";

export function EmployeeDetails({
  employee,
  systemRoles,
  linkPosition,
  onboarding,
  action,
}: {
  employee: Employee;
  systemRoles?: string[];
  linkPosition?: boolean;
  onboarding?: ReactNode;
  action?: ReactNode;
}) {
  const [work, setWork] = useState(false);
  return (
    <div className="employee-profile">
      <section className="panel profile-hero">
        <div className="profile-avatar">{initials(employee.fullName)}</div>
        <div className="profile-title">
          <div className="profile-name-line">
            <h2>{employee.fullName}</h2>
            {employee.onboardingClosedAt ? <span className="muted">Đã kết thúc tiếp nhận</span>
              : <StatusBadge value={employee.status} />}
          </div>
          <p>
            {[employee.positionName, employee.departmentName].filter(Boolean).join(" · ")}
          </p>
          <div className="profile-meta">
            <span>
              <Icon name="mail" />
              {employee.companyEmail || "Chưa có email công ty"}
            </span>
            <span>
              <Icon name="briefcase" />
              {employee.employeeCode}
            </span>
          </div>
        </div>
        {action && <div className="profile-action">{action}</div>}
      </section>
      <div className="employee-stats work-summary">
        <div className="panel">{vi.people.employeeType}<strong>{employee.employeeTypeName}</strong></div>
        <div className="panel">{vi.people.managementLevel}<strong>{employee.managementLevel ? titleCase(employee.managementLevel) : "—"}</strong></div>
        <div className="panel">Phòng ban / Nhóm<strong>{[employee.departmentName, employee.teamName].filter(Boolean).join(" · ") || "—"}</strong></div>
        <div className="panel">{vi.people.actualJoinDate}<strong>{formatDate(employee.actualJoinDate)}</strong></div>
      </div>
      <div className="employee-tabs" role="group" aria-label="Nội dung hồ sơ">
        <button aria-pressed={!work} onClick={() => setWork(false)}>Tổng quan</button>
        <button aria-pressed={work} onClick={() => setWork(true)}>Công việc</button>
      </div>
      {!work && onboarding}
      {work ? <EmployeeWork employee={employee} linkPosition={linkPosition} /> : <div className={employee.accountVisible ? "detail-grid" : ""}>
        <section className="panel detail-section">
          <div className="panel-heading">
            <div>
              <p className="eyebrow">Chi tiết nhân viên</p>
              <h2>Thông tin cá nhân</h2>
            </div>
          </div>
          <dl className="details-list">
            <Detail icon="user" label={vi.people.fullName} value={employee.fullName} />
            <Detail
              icon="calendar"
              label={vi.people.dateOfBirth}
              value={formatDate(employee.dateOfBirth)}
            />
            <Detail
              icon="user"
              label={vi.people.gender}
              value={employee.gender ? titleCase(employee.gender) : "—"}
            />
            <Detail icon="phone" label={vi.people.phone} value={employee.phone || "—"} />
            <Detail
              icon="mail"
              label={vi.people.personalEmail}
              value={employee.personalEmail || "—"}
            />
            <Detail
              icon="location"
              label={vi.people.address}
              value={employee.address || "—"}
              wide
            />
          </dl>
        </section>
        {employee.accountVisible && <section className="panel detail-section">
          <div className="panel-heading"><h2>Tài khoản hệ thống</h2></div>
          <dl className="details-list">
            <Detail icon="shield" label={vi.access.accountStatus}
              value={employee.accountStatus ? <StatusBadge value={employee.accountStatus} /> : "Chưa tạo tài khoản"} />
            {employee.accountUsername && <Detail icon="user" label={vi.access.username} value={employee.accountUsername} />}
            {Boolean(systemRoles?.length) && <Detail icon="shield" label="Vai trò bổ sung"
              value={systemRoles?.map(code => roleLabel(code)).join(", ")} wide />}
          </dl>
          {systemRoles === undefined && employee.accountId != null &&
            <Link className="button button-secondary" to={`/accounts/${employee.accountId}`}>Xem tài khoản</Link>}
        </section>}
      </div>}
    </div>
  );
}

export function EmployeeWork({ employee: e, readOnly = false, linkPosition, showReporting = true }: { employee: Employee; readOnly?: boolean; linkPosition?: boolean; showReporting?: boolean }) {
  const departmentPath = `/departments/${e.departmentId}`;
  return (
    <section className="panel detail-section employee-work">
      <div className="panel-heading"><h2>Thông tin công việc</h2></div>
      <dl className="details-list">
        <Detail icon="building" label={vi.people.departments} value={!readOnly && e.canViewDepartment && e.departmentId
          ? <Link to={departmentPath}>{e.departmentName}</Link> : e.departmentName ?? "—"} />
        <Detail icon="employees" label={vi.people.teams} value={!readOnly && e.canViewTeam && e.departmentId && e.teamId
          ? <Link to={`${departmentPath}/teams/${e.teamId}`}>{e.teamName}</Link> : e.teamName ?? "—"} />
        <Detail icon="briefcase" label={vi.people.positions} value={linkPosition && e.positionId
          ? <Link to={`/positions/${e.positionId}`}>{e.positionName}</Link> : e.positionName ?? "—"} />
        <Detail icon="briefcase" label={vi.people.employeeType} value={e.employeeTypeName} />
        <Detail icon="shield" label={vi.people.managementLevel} value={e.managementLevel ? titleCase(e.managementLevel) : "—"} />
        <Detail icon="calendar" label="Phân công hiện hành" value={e.assignmentFrom
          ? "Từ " + formatDate(e.assignmentFrom) + (e.assignmentTo ? " đến trước " + formatDate(e.assignmentTo) : "")
          : "Không có phân công hiệu lực"} />
        <Detail icon="briefcase" label={vi.people.employeeStatus} value={<StatusBadge value={e.status} />} />
        <Detail icon="calendar" label={vi.people.onboarding} value={e.onboardingClosedAt
          ? "Đã kết thúc " + formatDateTime(e.onboardingClosedAt)
          : e.actualJoinDate ? "Đã nhận việc" : e.status === "PENDING_ONBOARDING" ? titleCase(e.status) : "—"} />
        <Detail icon="calendar" label={vi.people.plannedJoinDate} value={formatDate(e.hireDate)} />
        <Detail icon="calendar" label={vi.people.actualJoinDate} value={formatDate(e.actualJoinDate)} />
        {e.terminationDate && <Detail icon="calendar" label="Ngày nghỉ việc" value={formatDate(e.terminationDate)} />}
        {readOnly && e.accountVisible && <Detail icon="shield" label={vi.access.accountStatus}
          value={e.accountStatus ? titleCase(e.accountStatus) : "Chưa tạo tài khoản"} />}
        {showReporting && e.managerFullName && <Detail icon="employees" label="Quản lý M1" value={e.managerFullName} />}
        {showReporting && e.m2 && <Detail icon="employees" label="Quản lý M2" value={e.m2.fullName} />}
        {showReporting && e.m3 && <Detail icon="employees" label="Quản lý M3" value={e.m3.fullName} />}
      </dl>
    </section>
  );
}

export function Detail({
  icon,
  label,
  value,
  wide,
}: {
  icon: Parameters<typeof Icon>[0]["name"];
  label: string;
  value: ReactNode;
  wide?: boolean;
}) {
  return (
    <div className={wide ? "detail-wide" : ""}>
      <dt>
        <Icon name={icon} />
        {label}
      </dt>
      <dd>{value}</dd>
    </div>
  );
}
