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
              {employee.companyEmail || "No company email"}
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
              <p className="eyebrow">Employee details</p>
              <h2>Personal information</h2>
            </div>
          </div>
          <dl className="details-list">
            <Detail icon="user" label="Full name" value={employee.fullName} />
            <Detail
              icon="calendar"
              label="Date of birth"
              value={formatDate(employee.dateOfBirth)}
            />
            <Detail
              icon="user"
              label="Gender"
              value={employee.gender ? titleCase(employee.gender) : "—"}
            />
            <Detail icon="phone" label="Phone" value={employee.phone || "—"} />
            <Detail
              icon="mail"
              label="Personal email"
              value={employee.personalEmail || "—"}
            />
            <Detail
              icon="location"
              label="Address"
              value={employee.address || "—"}
              wide
            />
          </dl>
        </section>
        <section className="panel detail-section">
          <div className="panel-heading">
            <div>
              <p className="eyebrow">Organization</p>
              <h2>Work information</h2>
            </div>
          </div>
          <dl className="details-list">
            <Detail
              icon="user"
              label="Employee ID"
              value={String(employee.id)}
            />
            <Detail
              icon="briefcase"
              label="Employee status"
              value={titleCase(employee.status)}
            />
            <Detail
              icon="building"
              label="Department"
              value={employee.departmentName ?? "—"}
            />
            <Detail
              icon="briefcase"
              label="Position"
              value={employee.positionName ?? "—"}
            />
            <Detail
              icon="employees"
              label="M1 manager"
              value={
                employee.managerFullName
                  ? `${employee.managerEmployeeCode} — ${employee.managerFullName}`
                  : "No manager"
              }
            />
            <Detail
              icon="calendar"
              label="Planned join date"
              value={formatDate(employee.hireDate)}
            />
            <Detail
              icon="calendar"
              label="Termination date"
              value={formatDate(employee.terminationDate)}
            />
            <Detail icon="calendar" label="Actual join date" value={formatDate(employee.actualJoinDate)} />
            {employee.onboardingClosedAt && <Detail icon="calendar" label="Onboarding closed" value={formatDate(employee.onboardingClosedAt)} />}
            <Detail icon="building" label="Team" value={employee.teamName ?? "—"} />
            <Detail icon="briefcase" label="Employee type" value={titleCase(employee.employeeTypeCode)} />
            <Detail icon="shield" label="Management level" value={employee.managementLevel ? titleCase(employee.managementLevel) : "—"} />
            <Detail icon="employees" label="M2 manager" value={employee.m2?.fullName ?? "—"} />
            <Detail icon="employees" label="M3 manager" value={employee.m3?.fullName ?? "—"} />
            <Detail
              icon="shield"
              label="System account"
              value={
                employee.accountId === null
                  ? "Not created"
                  : `Account #${employee.accountId}`
              }
            />
            {employee.accountId !== null && (
              <Detail
                icon="shield"
                label="Account status"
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
                label="Account username"
                value={employee.accountUsername}
              />
            )}
            {Boolean(systemRoles?.length) && (
              <Detail
                icon="shield"
                label="Additional roles"
                value={systemRoles?.join(", ") ?? "—"}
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
