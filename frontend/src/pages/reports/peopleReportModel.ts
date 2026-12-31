import type { EffectiveGrant } from "../../types";
import { hasGrant, nonSelfScopes, organizationScope } from "../../routes/permissions.ts";

export const canReadPeopleReport = (grants: readonly EffectiveGrant[] | undefined) => hasGrant(grants, "employee.view", nonSelfScopes);
export const canReadContractReport = (grants: readonly EffectiveGrant[] | undefined) => hasGrant(grants, "contract.view", organizationScope);
export const canReadMovementReport = (grants: readonly EffectiveGrant[] | undefined) => ["employee.view", "lifecycle.view"].every(p => hasGrant(grants, p, nonSelfScopes));
export const canReadKPIReport = (grants: readonly EffectiveGrant[] | undefined) => ["kpi.view_report", "kpi.view"].every(p => hasGrant(grants, p, nonSelfScopes));
export const reportId = (id: string | null | undefined) => !!id && /^[1-9]\d*$/.test(id) && BigInt(id) <= 9223372036854775807n;
export function reportDecimal(value: unknown) {
  if (typeof value !== "string" || !/^-?\d+(?:\.\d+)?$/.test(value)) return "Chưa khả dụng";
  const [integer, fraction] = value.split(".");
  return integer.replace(/\B(?=(\d{3})+(?!\d))/g, ".") + (fraction === undefined ? "" : "," + fraction);
}
export type ReportItem = Record<string, unknown>;
export interface ReadReport {
  meta: { state: string; businessDate: string; timezone: string; settingsId: string; settingsRevision: string; observedAt: string; definition: string };
  summary: Record<string, unknown>;
  breakdowns: Record<string, ReportItem[]>; options: Record<string, ReportItem[]>;
  items: ReportItem[]; total: number; page: number; size: number; availability: Record<string, string>;
}
export function movementReportPath(filters: URLSearchParams, page = 0) {
  const from = filters.get("from"), to = filters.get("to");
  const validDate = (value: string | null): value is string => !!value && /^[1-9]\d{3}-\d{2}-\d{2}$/.test(value)
    && Number.isFinite(Date.parse(value + "T00:00:00Z")) && new Date(value + "T00:00:00Z").toISOString().slice(0, 10) === value;
  if (!validDate(from) || !validDate(to) || from > to || !Number.isSafeInteger(page) || page < 0) return null;
  const query = new URLSearchParams({ from, to, page: String(page), size: "20" });
  for (const key of ["departmentId", "teamId", "kind"]) {
    const value = filters.get(key); if (!value) continue;
    if (key.endsWith("Id") && !reportId(value)) return null;
    if (key === "kind" && !["JOIN", "DEPARTURE", "TRANSFER", "INACTIVE", "RETURN"].includes(value)) return null;
    query.set(key, value);
  }
  return `/api/reports/people/movements?${query}`;
}
export function kpiReportPath(cycle: string, section: string, status = "", page = 0) {
  if (!reportId(cycle) || !["ASSIGNMENTS", "REVIEWS", "RESULTS", "BONUS"].includes(section) || !Number.isSafeInteger(page) || page < 0) return null;
  return `/api/reports/kpi?${new URLSearchParams({ cycleId: cycle, section, status, page: String(page), size: "20" })}`;
}
export function currentReportPath(kind: "people" | "contracts", filters: URLSearchParams, page = 0) {
  if (!Number.isSafeInteger(page) || page < 0) return null;
  const allowed = kind === "people" ? ["departmentId", "teamId", "employeeType", "status", "population", "search"]
    : ["departmentId", "employeeId", "status", "type", "timeState", "expiringSoon", "search", "startYear"];
  const query = new URLSearchParams({ page: String(page), size: "20" });
  for (const key of allowed) {
    const value = filters.get(key); if (!value) continue;
    if (key.endsWith("Id") && !reportId(value)) return null;
    if (value.length > 120) return null;
    query.set(key, value);
  }
  return `/api/reports/${kind === "people" ? "people" : "contracts"}/current?${query}`;
}
export function currentReportDrilldown(kind: "people" | "contracts", item: ReportItem) {
  const id = item[kind === "people" ? "employeeId" : "contractId"];
  return typeof id === "string" && reportId(id) ? `/${kind === "people" ? "employees" : "contracts"}/${id}` : null;
}
