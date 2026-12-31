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
    { permission: "resignation.decide_manager", scopes: nonSelfScopes },
    { permission: "resignation.decide_hr", scopes: organizationScope },
    { permission: "temporary_inactive.decide_manager", scopes: nonSelfScopes },
    { permission: "temporary_inactive.decide_hr", scopes: nonSelfScopes },
    { permission: "personnel_change.decide_minor", scopes: nonSelfScopes },
    { permission: "personnel_change.decide_major_hr", scopes: nonSelfScopes },
    { permission: "personnel_change.decide_major_ceo", scopes: nonSelfScopes },
  ],
  myAttendance: [{ permission: "attendance.view" }],
  myLeave: [{ permission: "leave.view", scopes: ["SELF"] }],
  myOvertime: [{ permission: "overtime.view", scopes: ["SELF"] }],
  myContracts: [{ permission: "contract.view", scopes: ["SELF"] }],
  myPayslips: [{ permission: "payslip.view_self", scopes: ["SELF"] }],
  myPerformance: [{ permission: "kpi.view", scopes: ["SELF"] }],
  myResignation: [{ permission: "employee.view_self", scopes: ["SELF"] }],
  contracts: [{ permission: "contract.view", scopes: organizationScope }],
  attendance: [{ permission: "attendance.view", scopes: nonSelfScopes }],
  schedules: [
    { permission: "attendance.manage_cycle", scopes: organizationScope },
    { permission: "attendance.manage_schedule", scopes: organizationScope },
    { permission: "attendance.manage_assignment", scopes: organizationScope },
    { permission: "attendance.manage_calendar", scopes: organizationScope },
    { permission: "attendance.preview_schedule", scopes: organizationScope },
    { permission: "attendance.view_schedule_source", scopes: nonSelfScopes },
  ],
  leaveApprovals: ["approve_hr","approve_manager","reroute","reject","cancel_approve","correct_request","create_for_others"].map(k=>({permission:"leave."+k,scopes:nonSelfScopes})),
  leaveBalances: [{ permission: "leave.view_compensatory", scopes: organizationScope }, { permission: "leave.administer_balance", scopes: organizationScope }, { permission: "leave.manage_assignment", scopes: organizationScope }, { permission: "leave.manage_policy", scopes: organizationScope }],
  overtime: [{ permission: "overtime.view", scopes: nonSelfScopes }, { permission: "overtime.manage_policy", scopes: organizationScope }],
  personnel: [{ permission: "lifecycle.view", scopes: nonSelfScopes }],
  temporaryInactive: [{ permission: "employee.view_self", scopes: ["SELF"] }],
  personnelChanges: [
    { permission: "lifecycle.view", scopes: nonSelfScopes },
    { permission: "employee.view", scopes: nonSelfScopes },
  ],
  kpi: [{ permission: "kpi.view", scopes: nonSelfScopes }],
  kpiFoundation: [{ permission: "kpi.view", scopes: organizationScope }],
  kpiBonus: [{ permission: "kpi.bonus_view", scopes: nonSelfScopes }],
  payrollPolicies: [{ permission: "payroll.view", scopes: organizationScope }, { permission: "payroll.view_plan_assignment", scopes: nonSelfScopes }, { permission: "payroll.view_compensation", scopes: nonSelfScopes }, { permission: "payroll.manage_pay_component", scopes: organizationScope }],
  payroll: [{ permission: "payroll.view", scopes: organizationScope }],
  reports: ["attendance.view", "leave.view", "overtime.view"].map(permission => ({ permission, scopes: nonSelfScopes })),
} satisfies Record<string, readonly RequiredGrant[]>;

export type RouteWithPermission = keyof typeof routePermissions;

export function hasGrant(grants: readonly EffectiveGrant[] | undefined, permission: string, scopes?: readonly DataScope[]) {
  return grants?.some((grant) => grant.permission === permission && (!scopes || scopes.includes(grant.scope))) ?? false;
}

export function workTaskKinds(grants: readonly EffectiveGrant[] | undefined) {
  const has = (permission: string) => hasGrant(grants, permission, nonSelfScopes);
  return [
    ...(has("attendance.view") && has("attendance.approve_missing_request") ? ["ATTENDANCE" as const] : []),
    ...(has("leave.view") && ["leave.approve_manager", "leave.approve_hr", "leave.reject"].some(has) ? ["LEAVE" as const] : []),
    ...(has("overtime.view") && has("overtime.approve") ? ["OVERTIME" as const] : []),
  ];
}

export function canOpenPersonnelTasks(grants: readonly EffectiveGrant[] | undefined): boolean {
  return canOpenRoute(grants, "personnelChanges") &&
    routePermissions.tasks.some(({ permission, scopes }) => hasGrant(grants, permission, scopes));
}

export function kpiTaskKinds(grants: readonly EffectiveGrant[] | undefined) {
  const has=(permission:string)=>hasGrant(grants,permission,nonSelfScopes);
  return [
    ...(has("kpi.view")&&has("kpi.review")?["MANAGER_REVIEW" as const]:[]),
    ...(has("kpi.view")&&has("kpi.approve")?["HR_APPROVAL" as const]:[]),
    ...(has("kpi.bonus_view")&&has("kpi.bonus_approve")?["BONUS_APPROVAL" as const]:[]),
  ];
}

export function canReadLifecycleTasks(grants: readonly EffectiveGrant[] | undefined, own: boolean): boolean {
  if (own) return hasGrant(grants, "lifecycle_task.view_self", ["SELF"]);
  return ["lifecycle_task.view", "lifecycle.view", "employee.view"].every(p => hasGrant(grants, p, nonSelfScopes));
}

export function canReadPayrollReport(grants: readonly EffectiveGrant[] | undefined) {
  return ["payroll.view", "payroll.view_report", "payroll.view_payslip"].every(p => hasGrant(grants, p, nonSelfScopes));
}

export function canViewPayrollHistory(grants: readonly EffectiveGrant[] | undefined) {
  return hasGrant(grants, "payroll.view", nonSelfScopes) && hasGrant(grants, "payroll.view_payslip", nonSelfScopes);
}

export function canExportPayrollReport(grants: readonly EffectiveGrant[] | undefined) {
  return canReadPayrollReport(grants) && hasGrant(grants, "payroll.export", nonSelfScopes);
}

export function canOpenRoute(grants: readonly EffectiveGrant[] | undefined, route: RouteWithPermission): boolean {
  if (!grants) return false;
  if (route === "payroll" && grants.some(g => ["payroll.view_payment", "payroll.view_adjustment"].includes(g.permission)
    && nonSelfScopes.includes(g.scope as typeof nonSelfScopes[number]) && !!g.source
    && !["EMPLOYEE", "TEAM_MANAGER", "DEPARTMENT_MANAGER", "CEO"].includes(g.source))) return true;
  if (route === "schedules" && canViewPeriods(grants)) return true;
  if (route === "leaveApprovals" && !hasGrant(grants,"leave.view",nonSelfScopes)) return false;
  if (route === "reports" && (canReadPayrollReport(grants) || hasGrant(grants,"employee.view",nonSelfScopes)
    || hasGrant(grants,"contract.view",organizationScope) || ["kpi.view_report","kpi.view"].every(p => hasGrant(grants,p,nonSelfScopes)))) return true;
  if (route === "payrollPolicies" && canViewPayrollHistory(grants)) return true;
  if (route === "overview") return true;
  const requirements: readonly RequiredGrant[] = routePermissions[route];
  if (route === "tasks") return workTaskKinds(grants).length > 0 || canOpenPersonnelTasks(grants)
    || canReadLifecycleTasks(grants, true) || canReadLifecycleTasks(grants, false) || kpiTaskKinds(grants).length>0;
  if (route === "temporaryInactive" && canOpenRoute(grants,"personnelChanges")) return true;
  if (route === "personnelChanges") return requirements.every(({permission, scopes}) => hasGrant(grants, permission, scopes));
  return requirements?.some(({ permission, scopes }) => hasGrant(grants, permission, scopes)) ?? false;
}

export function canViewPeriods(grants: readonly EffectiveGrant[] | undefined) {
  return hasGrant(grants, "attendance.view", nonSelfScopes) &&
    ["manage_period", "finalize_period", "reopen_period", "calculate", "manage_cycle"].some(p => hasGrant(grants, "attendance." + p, nonSelfScopes));
}
