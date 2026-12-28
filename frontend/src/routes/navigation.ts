import { vi } from "../locale/vi.ts";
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
  { id: "workspace", label: "Không gian làm việc", items: [
    ready("overview", "UI-02", vi.navigation.overview, "/dashboard", "dashboard", "overview"),
    ready("my-tasks", "UI-03", "Công việc của tôi", "/my-tasks", "tasks", "tasks"),
  ] },
  { id: "personal", label: "Cá nhân", items: [
    ready("profile", "UI-04", vi.access.myProfile, "/profile", "profile", "profile"),
    { ...ready("my-attendance", "UI-05", "Chấm công của tôi", "/my-attendance", "clock", "myAttendance"), eligibility: "linkedEmployee" },
    { ...ready("my-leave", "UI-06", "Nghỉ phép của tôi", "/my-leave", "calendarDays", "myLeave"), eligibility: "personalWorkflowsSupported" },
    { ...ready("my-overtime", "UI-07", "Làm thêm giờ của tôi", "/my-overtime", "user", "myOvertime"), eligibility: "personalWorkflowsSupported" },
    { ...ready("my-contracts", "UI-08", "Hợp đồng của tôi", "/my-contracts", "document", "myContracts"), eligibility: "linkedEmployee" },
    { ...ready("my-payslips", "UI-09", "Phiếu lương của tôi", "/my-payslips", "wallet", "myPayslips"), eligibility: "personalWorkflowsSupported" },
    pending("my-performance", "UI-10", "Đánh giá của tôi", "/my-performance", "target", "myPerformance", "PREVIEW", "personalWorkflowsSupported"),
    { ...ready("my-resignation", "UI-11", "Đơn nghỉ việc của tôi", "/my-resignation", "logout", "myResignation"), eligibility: "personalWorkflowsSupported" },
  ] },
  { id: "people", label: "Quản lý nhân sự", items: [
    ready("employees", "UI-12", vi.people.employees, "/employees", "employees", "employees"),
    { id: "organization", label: vi.people.organization, icon: "building", children: [
      ready("departments", "UI-15", vi.people.departments, "/departments", "departments", "departments"),
      ready("positions", "UI-17", vi.people.positions, "/positions", "positions", "positions"),
    ] },
    ready("contracts", "UI-18", vi.navigation.contracts, "/contracts", "briefcase", "contracts"),
  ] },
  { id: "hr", label: "Nghiệp vụ HR", items: [
    { id: "attendance", label: vi.navigation.attendance, icon: "calendarDays", children: [
      ready("attendance-management", "UI-20", "Quản lý chấm công", "/attendance", "calendar", "attendance"),
      ready("work-schedules", "UI-21", vi.navigation.workScheduleAndClosing, "/work-schedules", "clock", "schedules"),
    ] },
    { id: "leave-management", label: vi.navigation.leaveManagement, icon: "clipboardCheck", children: [
      ready("leave-approvals", "UI-22", "Duyệt nghỉ phép", "/leave-approvals", "tasks", "leaveApprovals"),
      ready("leave-balances", "UI-23", "Loại phép và số ngày còn lại", "/leave-balances", "calendar", "leaveBalances"),
    ] },
    ready("overtime-management", "UI-24", vi.navigation.overtimeManagement, "/overtime", "clock", "overtime"),
    { id: "personnel", label: "Đề nghị nhân sự", icon: "employees", children: [
      ready("personnel-changes", "UI-25", vi.navigation.personnelChanges, "/personnel-changes", "transfer", "personnelChanges"),
      ready("temporary-inactive", "UI-26", "Tạm ngừng làm việc", "/temporary-inactive", "user", "temporaryInactive"),
      ready("resignations", "UI-27", "Quản lý nghỉ việc", "/resignations", "logout", "personnelChanges"),
    ] },
  ] },
  { id: "talent-finance", label: "Nhân sự và tài chính", items: [
    { id: "kpi", label: vi.navigation.kpiManagement, icon: "positions", children: [
      ready("kpi-cycles", "UI-28", "Kỳ và tiêu chí KPI", "/kpi-cycles", "calendar", "kpiFoundation"),
      ready("kpi-reviews", "UI-29", "Giao và đánh giá KPI", "/kpi-reviews", "target", "kpi"),
      pending("kpi-bonus", null, "Quản lý thưởng KPI", "/kpi-bonus", "wallet", "kpiBonus", "PREVIEW"),
    ] },
    { id: "payroll", label: vi.navigation.payroll, icon: "wallet", children: [
      ready("payroll-policies", "UI-31", "Chính sách lương và phúc lợi", "/payroll-policies", "wallet", "payrollPolicies"),
      ready("payroll-management", "UI-32", "Quản lý bảng lương", "/payroll", "receipt", "payroll"),
    ] },
  ] },
  { id: "system", label: "Hệ thống", items: [
    ready("reports", "UI-33", "Báo cáo và phân tích", "/reports", "chart", "reports"),
    { id: "access-management", label: "Quản lý truy cập", icon: "shield", children: [
      ready("accounts", "UI-34", vi.access.accounts, "/accounts", "accounts", "accounts"),
      ready("management-levels", "UI-35", vi.people.managementLevel, "/management-levels", "positions", "access"),
      ready("roles", "UI-36", vi.access.rolesAndPermissions, "/access", "shield", "access"),
    ] },
  ] },
];

export const navigationItems = navigationCatalog.flatMap(section => section.items.flatMap(item => "children" in item ? item.children : [item]));

export function navigationState(grants: readonly EffectiveGrant[] | undefined, item: NavigationItem, permission: RouteWithPermission | undefined = item.route,
  context?: NavigationContext | null, preview = developmentNavigationPreview): "enabled" | "hidden" {
  if (item.availability === "hold" || item.bindingStatus === "UNMAPPED_DO_NOT_GRANT" ||
      (item.bindingStatus === "PREVIEW" && (!preview || item.availability !== "unimplemented")) ||
      !item.route || !permission || !canOpenRoute(grants, permission)) return "hidden";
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

export function navigationHeading(pathname: string, sections: readonly NavigationSection[]) {
  const path = pathname.toLowerCase().replace(/\/+$/, "");
  if (path === "/change-password") return { area: vi.access.account, title: vi.access.changePassword };

  const match = sections.flatMap(section => section.items.flatMap(entry => "children" in entry
    ? entry.children.map(item => ({ area: entry.label, item }))
    : [{ area: section.label, item: entry }]))
    .filter(({ item }) => path === item.to || path.startsWith(item.to + "/"))
    .sort((a, b) => b.item.to.length - a.item.to.length)[0];
  if (!match) return { area: null, title: "PeopleBase" };

  const { area, item } = match;
  if (item.id === "departments" && /^\/departments\/\d+/.test(path)) return { area, title: "Chi tiết phòng ban và nhóm" };
  if (item.id === "positions" && /^\/positions\/\d+$/.test(path)) return { area, title: "Chi tiết chức danh" };
  return { area, title: item.label };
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
  const personnel = navigationItems.find(entry => entry.id === "personnel-changes")!;
  const detail = /^\/(my-resignation|resignations|contracts)\/[1-9]\d*$/.exec(path);
  if (detail && navigationState(grants, navigationItems.find(entry => entry.id === detail[1])!, undefined, context, preview) === "enabled") return from;
  const inactive = navigationItems.find(entry => entry.id === "temporary-inactive")!;
  if (/^\/temporary-inactive\/[1-9]\d*$/.test(path) &&
      navigationState(grants, inactive, undefined, context, preview) === "enabled") return from;
  if (/^\/personnel-changes\/(?:history\/)?[1-9]\d*$/.test(path) &&
      navigationState(grants, personnel, undefined, context, preview) === "enabled") return from;
  if (/^\/accounts\/[1-9]\d*$/.test(path) && navigationState(grants, accounts, undefined, context, preview) === "enabled") return from;
  const levels = navigationItems.find(entry => entry.id === "management-levels")!;
  const roles = navigationItems.find(entry => entry.id === "roles")!;
  if (/^\/access\/(new|catalog|matrix|scopes|audit|[1-9]\d*(?:\/(?:edit|permissions))?)$/.test(path) && navigationState(grants, roles, undefined, context, preview) === "enabled") return from;
  if (/^\/management-levels\/(matrix|audit|(?:EMPLOYEE|TEAM_MANAGER|DEPARTMENT_MANAGER|CEO)(?:\/edit)?)$/.test(path) && navigationState(grants, levels, undefined, context, preview) === "enabled") return from;
  return "/dashboard";
}
