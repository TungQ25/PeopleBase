import type { EffectiveGrant, AccountStatus } from "../types";
import { hasGrant, organizationScope } from "../routes/permissions.ts";
import type { AuthorizedDashboardResult } from "./widgets";

export interface AdminContext { accountType?: string; grants?: readonly EffectiveGrant[] }
export interface AccountSummary { total: number; active: number; pendingActivation: number; locked: number; disabled: number }
export interface AdminSources {
  accounts?: { summary: AccountSummary }; roles?: { summary: { active: number } };
  levels?: { levels: { code: string }[] };
}
export function adminDashboardSources(account: AdminContext | null | undefined) {
  const owner = account?.accountType === "SYSTEM_OWNER";
  return { accounts: owner && hasGrant(account?.grants, "account.view", organizationScope),
    roles: owner && hasGrant(account?.grants, "role.view", organizationScope) };
}
const count = (value: unknown): value is number => typeof value === "number" && Number.isSafeInteger(value) && value >= 0;
export function validAccountSummary(value: AccountSummary | undefined) {
  return value != null && [value.total, value.active, value.pendingActivation, value.locked, value.disabled].every(count)
    && value.total === value.active + value.pendingActivation + value.locked + value.disabled;
}
export function validLevels(value: AdminSources["levels"]) {
  return value != null && Array.isArray(value.levels) && value.levels.every(v => v != null && typeof v === "object" && typeof v.code === "string" && v.code.length > 0)
    && new Set(value.levels.map(v => v.code)).size === value.levels.length;
}
export function adminDashboardResults(account: AdminContext | null | undefined, data: AdminSources): AuthorizedDashboardResult[] {
  const enabled = adminDashboardSources(account), results: AuthorizedDashboardResult[] = [];
  const metric = (widgetId: string, permissionCode: string, resultKey: string, value: number) => results.push({
    widgetId, permissionCode, resultKey, value, kind: "summary_card", destinationId: "source", scopeKey: "IAM_ORGANIZATION", scopeLabel: "Toàn tổ chức",
    detail: "Theo trạng thái lưu trữ tại nguồn", });
  const action = (widgetId: string, permissionCode: string, resultKey: string) => results.push({
    widgetId, permissionCode, resultKey, kind: "quick_action", destinationId: "source", scopeKey: "IAM_ORGANIZATION", scopeLabel: "Theo quyền đọc hiện hành" });
  if (enabled.accounts && validAccountSummary(data.accounts?.summary)) {
    const summary = data.accounts!.summary;
    for (const [suffix, field, query] of [["total-accounts", "total", "all"], ["active-accounts", "active", "ACTIVE"],
      ["pending-activation", "pendingActivation", "PENDING_ACTIVATION"], ["locked-accounts", "locked", "LOCKED"]] as const)
      metric(`card.${suffix}.system_owner_business_constraints`, "account.view", `account-directory:${query}`, summary[field]);
    action("action.manage-accounts.system_owner_business_constraints", "account.view", "account-directory:all");
  }
  if (enabled.roles && validLevels(data.levels)) {
    metric("card.management-levels.system_owner_business_constraints", "role.view", "management-levels:catalog", data.levels!.levels.length);
    action("action.management-levels.system_owner_business_constraints", "role.view", "management-levels:catalog");
  }
  if (enabled.roles && count(data.roles?.summary?.active)) {
    metric("card.active-roles.system_owner_business_constraints", "role.view", "role-directory:active=true", data.roles!.summary.active);
    action("action.roles-permissions.system_owner_business_constraints", "role.view", "role-directory:all");
  }
  return results;
}
export function dashboardAccountStatus(value: string | null): AccountStatus | undefined | null {
  if (value == null || value === "") return undefined;
  return ["PENDING_ACTIVATION", "ACTIVE", "LOCKED", "DISABLED"].includes(value) ? value as AccountStatus : null;
}
export function dashboardRoleActive(value: string | null): "" | "true" | "false" | null {
  return value == null || value === "" ? "" : value === "true" || value === "false" ? value : null;
}
