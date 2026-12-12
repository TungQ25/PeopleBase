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
  action,
}: {
  employee: Employee;
  systemRoles?: string[];
  action?: ReactNode;
}) {
  return (
    <>
      <section className="panel profile-hero">
        <div className="profile-avatar">{initials(employee.fullName)}</div>
        <div className="profile-title">
          <div className="profile-name-line">
            <h2>{employee.fullName}</h2>
            <StatusBadge value={employee.status} />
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
      <div className="detail-grid">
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
        <section className="panel detail-section">
          <div className="panel-heading">
            <div>
              <p className="eyebrow">{vi.people.organization}</p>
              <h2>Thông tin công việc</h2>
            </div>
          </div>
          <dl className="details-list">
            <Detail
              icon="user"
              label={vi.people.employeeCode}
              value={String(employee.id)}
            />
            <Detail
              icon="briefcase"
              label={vi.people.employeeStatus}
              value={titleCase(employee.status)}
            />
            <Detail
              icon="building"
              label={vi.people.departments}
              value={employee.departmentName ?? "—"}
            />
            <Detail
              icon="briefcase"
              label={vi.people.positions}
              value={employee.positionName ?? "—"}
            />
            <Detail
              icon="employees"
              label="Quản lý M1"
              value={
                employee.managerFullName
                  ? `${employee.managerEmployeeCode} — ${employee.managerFullName}`
                  : vi.people.noManager
              }
            />
            <Detail
              icon="calendar"
              label={vi.people.plannedJoinDate}
              value={formatDate(employee.hireDate)}
            />
            <Detail
              icon="calendar"
              label="Ngày nghỉ việc"
              value={formatDate(employee.terminationDate)}
            />
            <Detail icon="calendar" label={vi.people.actualJoinDate} value={formatDate(employee.actualJoinDate)} />
            {employee.onboardingClosedAt && <Detail icon="calendar" label="Đã kết thúc tiếp nhận" value={formatDate(employee.onboardingClosedAt)} />}
            <Detail icon="building" label={vi.people.teams} value={employee.teamName ?? "—"} />
            <Detail icon="briefcase" label={vi.people.employeeType} value={titleCase(employee.employeeTypeCode)} />
            <Detail icon="shield" label={vi.people.managementLevel} value={employee.managementLevel ? titleCase(employee.managementLevel) : "—"} />
            <Detail icon="employees" label="Quản lý M2" value={employee.m2?.fullName ?? "—"} />
            <Detail icon="employees" label="Quản lý M3" value={employee.m3?.fullName ?? "—"} />
            <Detail
              icon="shield"
              label="Tài khoản hệ thống"
              value={
                employee.accountId === null
                  ? "Chưa tạo"
                  : `Tài khoản số ${employee.accountId}`
              }
            />
            {employee.accountId !== null && (
              <Detail
                icon="shield"
                label={vi.access.accountStatus}
                value={
                  employee.accountStatus
                    ? titleCase(employee.accountStatus)
                    : "—"
                }
              />
            )}
            {employee.accountUsername && (
              <Detail
                icon="user"
                label={vi.access.username}
                value={employee.accountUsername}
              />
            )}
            {Boolean(systemRoles?.length) && (
              <Detail
                icon="shield"
                label="Vai trò bổ sung"
                value={systemRoles?.map(code => roleLabel(code)).join(", ") ?? "—"}
              />
            )}
          </dl>
        </section>
      </div>
    </>
  );
}

function Detail({
  icon,
  label,
  value,
  wide,
}: {
  icon: Parameters<typeof Icon>[0]["name"];
  label: string;
  value: string;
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
