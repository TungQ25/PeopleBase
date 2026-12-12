import { canOpenRoute } from "./permissions.ts";
import type { RouteWithPermission } from "./permissions.ts";
import type { EffectiveGrant, NavigationContext } from "../types";
import type { IconName } from "../components/Icon";

export type ModuleAvailability = "implemented" | "unimplemented" | "hold";
export interface NavigationItem {
  id: string;
  uiId: string | null;
  label: string;
  icon: IconName;
  /** Reserved client route, independent from the Figma UI-ID and Backend endpoint. */
  to: string;
  route?: RouteWithPermission;
  bindingStatus: "VERIFIED" | "PREVIEW" | "UNMAPPED_DO_NOT_GRANT";
  availability: ModuleAvailability;
  eligibility?: keyof NavigationContext;
}
export interface NavigationGroup { id: string; label: string; icon: IconName; children: NavigationItem[] }
export interface NavigationSection { id: string; label: string; items: (NavigationItem | NavigationGroup)[] }

const ready = (id: string, uiId: string, label: string, to: string, icon: IconName, route: RouteWithPermission): NavigationItem =>
  ({ id, uiId, label, to, icon, route, bindingStatus: "VERIFIED", availability: "implemented" });
const pending = (id: string, uiId: string | null, label: string, to: string, icon: IconName, route: RouteWithPermission,
  bindingStatus: "VERIFIED" | "PREVIEW" = "VERIFIED", eligibility?: keyof NavigationContext): NavigationItem =>
  ({ id, uiId, label, to, icon, route, bindingStatus, availability: "unimplemented", eligibility });

/** Preview aliases only expose a placeholder. Vite production builds cannot enable them. */
export const developmentNavigationPreview = import.meta.env?.DEV === true && import.meta.env?.VITE_NAVIGATION_PREVIEW === "true";

/** Full current Sidebar hierarchy. Details/forms/workflows are not extra menu rows.
 * Verified navigation capability does not authorize an unfinished business API.
 * Preview aliases are explicitly gated to a development build; unresolved UI-IDs remain null.
 */
export const navigationCatalog: readonly NavigationSection[] = [
  { id: "workspace", label: "Workspace", items: [
    ready("overview", "UI-02", "Overview", "/dashboard", "dashboard", "overview"),
    pending("my-tasks", "UI-03", "My Tasks", "/my-tasks", "tasks", "tasks", "PREVIEW"),
  ] },
  { id: "personal", label: "Personal", items: [
    ready("profile", "UI-04", "My Profile", "/profile", "profile", "profile"),
    pending("my-attendance", "UI-05", "My Attendance", "/my-attendance", "clock", "myAttendance", "VERIFIED", "linkedEmployee"),
    pending("my-leave", "UI-06", "My Leave", "/my-leave", "calendar", "myLeave", "PREVIEW", "personalWorkflowsSupported"),
    pending("my-overtime", "UI-07", "My Overtime", "/my-overtime", "calendar", "myOvertime", "PREVIEW", "personalWorkflowsSupported"),
    pending("my-contracts", "UI-08", "My Contracts", "/my-contracts", "document", "myContracts", "VERIFIED", "linkedEmployee"),
    pending("my-payslips", "UI-09", "My Payslips", "/my-payslips", "wallet", "myPayslips", "PREVIEW", "personalWorkflowsSupported"),
    pending("my-performance", "UI-10", "My Performance", "/my-performance", "target", "myPerformance", "PREVIEW", "personalWorkflowsSupported"),
    pending("my-resignation", "UI-11", "My Resignation", "/my-resignation", "logout", "myResignation", "PREVIEW", "personalWorkflowsSupported"),
  ] },
  { id: "people", label: "People Management", items: [
    ready("employees", "UI-12", "Employees", "/employees", "employees", "employees"),
    { id: "organization", label: "Organization", icon: "building", children: [
      ready("departments", "UI-15", "Departments", "/departments", "departments", "departments"),
      ready("positions", "UI-17", "Positions", "/positions", "positions", "positions"),
    ] },
    pending("contracts", "UI-18", "Contracts", "/contracts", "briefcase", "contracts"),
  ] },
  { id: "hr", label: "HR Operations", items: [
    { id: "attendance", label: "Attendance", icon: "calendar", children: [
      pending("attendance-management", "UI-20", "Attendance Management", "/attendance", "calendar", "attendance"),
      pending("work-schedules", "UI-21", "Work Schedule & Closing", "/work-schedules", "clock", "schedules", "PREVIEW"),
    ] },
    { id: "leave-management", label: "Leave Management", icon: "calendar", children: [
      pending("leave-approvals", "UI-22", "Leave Approvals", "/leave-approvals", "positions", "leaveApprovals", "PREVIEW"),
      pending("leave-balances", "UI-23", "Leave Types & Balances", "/leave-balances", "calendar", "leaveBalances", "PREVIEW"),
    ] },
    pending("overtime-management", "UI-24", "Overtime Management", "/overtime", "clock", "overtime"),
    { id: "personnel", label: "Personnel Requests", icon: "employees", children: [
      pending("personnel-changes", "UI-25", "Personnel Changes", "/personnel-changes", "transfer", "personnel"),
      pending("temporary-inactive", "UI-26", "Temporary Inactive", "/temporary-inactive", "user", "personnel"),
      pending("resignations", "UI-27", "Resignation Management", "/resignations", "logout", "personnel"),
    ] },
  ] },
  { id: "talent-finance", label: "Talent & Finance", items: [
    { id: "kpi", label: "KPI Management", icon: "positions", children: [
      pending("kpi-cycles", null, "KPI Cycles & Criteria", "/kpi-cycles", "calendar", "kpi"),
      pending("kpi-reviews", null, "KPI Assignment & Reviews", "/kpi-reviews", "target", "kpi"),
      pending("kpi-bonus", null, "KPI Bonus Management", "/kpi-bonus", "wallet", "kpiBonus", "PREVIEW"),
    ] },
    { id: "payroll", label: "Payroll", icon: "briefcase", children: [
      pending("payroll-policies", null, "Compensation & Payroll Policies", "/payroll-policies", "wallet", "payroll", "PREVIEW"),
      pending("payroll-management", "UI-32", "Payroll Management", "/payroll", "document", "payroll"),
    ] },
  ] },
  { id: "system", label: "System", items: [
    pending("reports", null, "Reports & Analytics", "/reports", "chart", "reports", "PREVIEW"),
    { id: "access-management", label: "Access Management", icon: "shield", children: [
      ready("accounts", "UI-34", "Accounts", "/accounts", "accounts", "accounts"),
      ready("management-levels", "UI-35", "Management Levels", "/management-levels", "positions", "access"),
      ready("roles", "UI-36", "Roles & Permissions", "/access", "shield", "access"),
    ] },
  ] },
];

export const navigationItems = navigationCatalog.flatMap(section => section.items.flatMap(item => "children" in item ? item.children : [item]));

export function navigationState(grants: readonly EffectiveGrant[] | undefined, item: NavigationItem, permission: RouteWithPermission | undefined = item.route,
  context?: NavigationContext | null, preview = developmentNavigationPreview): "enabled" | "hidden" {
  if (item.availability === "hold" || item.bindingStatus === "UNMAPPED_DO_NOT_GRANT" ||
      item.bindingStatus === "PREVIEW" && !preview || !item.route || !permission || !canOpenRoute(grants, permission)) return "hidden";
  if (item.eligibility && context?.[item.eligibility] !== true) return "hidden";
  return "enabled";
}

export function visibleNavigation(grants: readonly EffectiveGrant[] | undefined, context?: NavigationContext | null, preview = developmentNavigationPreview): NavigationSection[] {
  return navigationCatalog.flatMap((section) => {
    const items = section.items.flatMap((item): (NavigationItem | NavigationGroup)[] => {
      if (!("children" in item)) return navigationState(grants, item, undefined, context, preview) !== "hidden" ? [item] : [];
      const children = item.children.filter((child) => navigationState(grants, child, undefined, context, preview) !== "hidden");
      return children.length ? [{ ...item, children }] : [];
    });
    return items.length ? [{ ...section, items }] : [];
  });
}

export function navigationTitle(pathname: string, grants: readonly EffectiveGrant[] | undefined, context?: NavigationContext | null) {
  if (pathname === "/change-password") return "Change Password";
  const item = navigationItems.filter(item => navigationState(grants, item, undefined, context) === "enabled" &&
      (pathname === item.to || pathname.startsWith(item.to + "/")))
    .sort((a, b) => b.to.length - a.to.length)[0];
  if (item?.id === "departments" && /^\/departments\/\d+/.test(pathname)) return "Department Detail & Teams";
  if (item?.id === "positions" && /^\/positions\/\d+$/.test(pathname)) return "Position Detail";
  return item?.label ?? "PeopleBase";
}

export function navigationBreadcrumb(id: string): string[] {
  for (const section of navigationCatalog) for (const entry of section.items) {
    if (!("children" in entry) && entry.id === id) return [section.label, entry.label];
    if ("children" in entry) {
      const child = entry.children.find(item => item.id === id);
      if (child) return [section.label, entry.label, child.label];
    }
  }
  return [];
}

/** Restore only authorized internal routes, including guarded Under Development destinations. */
export function postLoginPath(from: unknown, grants: readonly EffectiveGrant[] | undefined, context?: NavigationContext | null, preview = developmentNavigationPreview) {
  if (typeof from !== "string" || !from.startsWith("/") || from.includes("\\") || [...from].some(c => c.charCodeAt(0) <= 32)) return "/dashboard";
  const path = from.split(/[?#]/)[0];
  if (["/dashboard", "/change-password"].includes(path)) return from;
  const item = navigationItems.find(entry => entry.to === path);
  if (item && navigationState(grants, item, undefined, context, preview) === "enabled") return from;
  const departments = navigationItems.find(entry => entry.id === "departments")!;
  if (/^\/departments\/[1-9]\d*(?:\/teams\/[1-9]\d*)?$/.test(path) && navigationState(grants, departments, "organizationDetail", context, preview) === "enabled") return from;
  const positions = navigationItems.find(entry => entry.id === "positions")!;
  if (/^\/positions\/[1-9]\d*$/.test(path) && navigationState(grants, positions, undefined, context, preview) === "enabled") return from;
  const employees = navigationItems.find(entry => entry.id === "employees")!;
  if (path === "/employees/new" && navigationState(grants, employees, "addEmployee", context, preview) === "enabled") return from;
  if (/^\/employees\/\d+(\/edit)?$/.test(path) && navigationState(grants, employees, undefined, context, preview) === "enabled" &&
      (!path.endsWith("/edit") || canOpenRoute(grants, "editEmployee"))) return from;
  const accounts = navigationItems.find(entry => entry.id === "accounts")!;
  if (/^\/accounts\/[1-9]\d*$/.test(path) && navigationState(grants, accounts, undefined, context, preview) === "enabled") return from;
  const levels = navigationItems.find(entry => entry.id === "management-levels")!;
  const roles = navigationItems.find(entry => entry.id === "roles")!;
  if (/^\/access\/(new|catalog|matrix|scopes|audit|[1-9]\d*(?:\/(?:edit|permissions))?)$/.test(path) && navigationState(grants, roles, undefined, context, preview) === "enabled") return from;
  if (/^\/management-levels\/(matrix|audit|(?:EMPLOYEE|TEAM_MANAGER|DEPARTMENT_MANAGER|CEO)(?:\/edit)?)$/.test(path) && navigationState(grants, levels, undefined, context, preview) === "enabled") return from;
  return "/dashboard";
}
