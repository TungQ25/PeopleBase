import type { DataScope, EffectiveGrant } from "../types";

export const organizationScope = ["ORGANIZATION"] as const;
export const nonSelfScopes = ["TEAM", "DEPARTMENT", "ORGANIZATION"] as const;

interface RequiredGrant {
  permission: string;
  scopes?: readonly DataScope[];
}

const routePermissions = {
  overview: [],
  profile: [{ permission: "employee.view_self", scopes: ["SELF"] }],
  departments: [
    { permission: "organization.view", scopes: nonSelfScopes },
    { permission: "employee.create", scopes: nonSelfScopes },
    { permission: "employee.view", scopes: nonSelfScopes },
  ],
  positions: [
    { permission: "organization.view", scopes: organizationScope },
    { permission: "employee.create" },
  ],
  organizationDetail: [{ permission: "organization.view", scopes: nonSelfScopes }],
  access: [{ permission: "role.view", scopes: organizationScope }],
  employees: [{ permission: "employee.view" }],
  addEmployee: [{ permission: "employee.create", scopes: nonSelfScopes }],
  editEmployee: [{ permission: "employee.update" }],
  accounts: [{ permission: "account.view" }],
  tasks: [
    { permission: "personnel_change.decide_minor", scopes: nonSelfScopes },
    { permission: "personnel_change.decide_major_hr", scopes: nonSelfScopes },
    { permission: "personnel_change.decide_major_ceo", scopes: nonSelfScopes },
  ],
  myAttendance: [{ permission: "attendance.view" }],
  myLeave: [{ permission: "leave.create", scopes: ["SELF"] }, { permission: "leave.view", scopes: ["SELF"] }],
  myOvertime: [{ permission: "overtime.create", scopes: ["SELF"] }, { permission: "overtime.view", scopes: ["SELF"] }],
  myContracts: [{ permission: "contract.view" }],
  myPayslips: [{ permission: "payslip.view_self", scopes: ["SELF"] }],
  myPerformance: [{ permission: "kpi.view" }],
  myResignation: [{ permission: "lifecycle.view" }],
  contracts: [{ permission: "contract.view", scopes: nonSelfScopes }],
  attendance: [{ permission: "attendance.view", scopes: nonSelfScopes }],
  schedules: [{ permission: "attendance.view", scopes: nonSelfScopes }, { permission: "attendance.finalize", scopes: nonSelfScopes }],
  leaveApprovals: [{ permission: "leave.approve", scopes: nonSelfScopes }, { permission: "leave.reject", scopes: nonSelfScopes }],
  leaveBalances: [{ permission: "leave.view", scopes: nonSelfScopes }],
  overtime: [{ permission: "overtime.view", scopes: nonSelfScopes }, { permission: "overtime.approve", scopes: nonSelfScopes }],
  personnel: [{ permission: "lifecycle.view", scopes: nonSelfScopes }],
  personnelChanges: [
    { permission: "lifecycle.view", scopes: nonSelfScopes },
    { permission: "employee.view", scopes: nonSelfScopes },
  ],
  kpi: [{ permission: "kpi.view", scopes: nonSelfScopes }],
  kpiBonus: [{ permission: "kpi.approve", scopes: nonSelfScopes }, { permission: "payroll.run", scopes: nonSelfScopes }],
  payroll: [{ permission: "payroll.view", scopes: nonSelfScopes }],
  reports: ["employee.view", "attendance.view", "leave.view", "kpi.view", "payroll.view"].map(permission => ({ permission, scopes: nonSelfScopes })),
} satisfies Record<string, readonly RequiredGrant[]>;

export type RouteWithPermission = keyof typeof routePermissions;

export function hasGrant(grants: readonly EffectiveGrant[] | undefined, permission: string, scopes?: readonly DataScope[]) {
  return grants?.some((grant) => grant.permission === permission && (!scopes || scopes.includes(grant.scope))) ?? false;
}

export function canOpenRoute(grants: readonly EffectiveGrant[] | undefined, route: RouteWithPermission) {
  if (!grants) return false;
  if (route === "overview") return true;
  const requirements: readonly RequiredGrant[] = routePermissions[route];
  if (route === "tasks" && !canOpenRoute(grants, "personnelChanges")) return false;
  if (route === "personnelChanges") return requirements.every(({permission, scopes}) => hasGrant(grants, permission, scopes));
  return requirements?.some(({ permission, scopes }) => hasGrant(grants, permission, scopes)) ?? false;
}
