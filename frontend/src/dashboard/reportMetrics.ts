import type { EffectiveGrant } from "../types";
import { hasGrant, organizationScope } from "../routes/permissions.ts";
import { canReadPeopleReport, canReadContractReport, type ReadReport } from "../pages/reports/peopleReportModel.ts";
import type { AuthorizedDashboardResult } from "./widgets";

export function reportDashboardSources(grants: readonly EffectiveGrant[] | undefined) {
  return { people: canReadPeopleReport(grants), contracts: canReadContractReport(grants) };
}
const count = (value: unknown): value is number => typeof value === "number" && Number.isSafeInteger(value) && value >= 0;
export function validPeopleMetrics(data: ReadReport | undefined) {
  if (!data || data.meta?.state !== "AVAILABLE" || data.meta.definition !== "HR_CURRENT_SNAPSHOT_V1") return false;
  const { total, activeHeadcount, employedHeadcount } = data.summary;
  return count(total) && count(activeHeadcount) && count(employedHeadcount) && activeHeadcount <= employedHeadcount && employedHeadcount <= total;
}
export function validContractMetrics(data: ReadReport | undefined) {
  return !!data && data.meta?.state === "AVAILABLE" && data.meta.definition === "H03_CURRENT_PERSISTED_AND_DATE_SEMANTICS_V1"
    && data.availability?.expiryWarningDays === "30" && count(data.summary.total) && count(data.summary.expiringSoon) && data.summary.expiringSoon <= data.summary.total;
}
export function reportDashboardResults(grants: readonly EffectiveGrant[] | undefined, data: { people?: ReadReport; contracts?: ReadReport }): AuthorizedDashboardResult[] {
  const enabled = reportDashboardSources(grants), out: AuthorizedDashboardResult[] = [];
  const metric = (widgetId: string, permissionCode: string, resultKey: string, value: number, source: ReadReport) => out.push({
    widgetId, permissionCode, resultKey, value, kind: "summary_card", destinationId: "source", scopeKey: "AUTHORIZED_REPORT_SOURCE",
    scopeLabel: "Trong phạm vi được xem", detail: `${source.meta.businessDate} · ${source.meta.timezone}`,
  });
  if (enabled.people && validPeopleMetrics(data.people)) {
    const source = data.people!;
    if (hasGrant(grants, "employee.view", organizationScope)) metric("card.active-employees.organization", "employee.view", "HR:CURRENT:ACTIVE", source.summary.activeHeadcount as number, source);
    metric("card.active-employees.role_default_scope", "employee.view", "HR:CURRENT:ACTIVE", source.summary.activeHeadcount as number, source);
    metric("card.headcount.role_default_scope", "employee.view", "HR:CURRENT:EMPLOYED", source.summary.employedHeadcount as number, source);
  }
  if (enabled.contracts && validContractMetrics(data.contracts)) metric("card.expiring-contracts.role_default_scope", "contract.view", "H03:CURRENT:EXPIRING_30", data.contracts!.summary.expiringSoon as number, data.contracts!);
  return out;
}
