import type { EffectiveGrant } from "../../types";
import { roleGrant } from "../payroll-finance/model.ts";

export const financeReportPermissions = ["payroll.view", "payroll.view_report", "payroll.view_payslip", "payroll.view_payment"] as const;
export function canReadFinanceReport(grants: readonly EffectiveGrant[] | undefined) {
  return financeReportPermissions.every(permission => roleGrant(grants, permission));
}
export function canReadFinanceAdjustmentReport(grants: readonly EffectiveGrant[] | undefined) {
  return ["payroll.view", "payroll.view_report", "payroll.view_payslip", "payroll.view_adjustment"].every(permission => roleGrant(grants, permission));
}
export interface AdjustmentReportData {
  periodId: string; basis: "ORIGIN" | "TARGET"; businessDate: string; timezone: string; settingsRevision: string;
  counts: Record<string, number>; total: number; page: number; size: number;
  items: { id: string; employeeId: string; originPeriodId: string; targetPeriodId: string; originRunId: string;
    originItemId: string; sourceKind: string; oldSourceId: string; newSourceId: string; signedAmount: string;
    status: string; handoverId: string; handoverRevision: number; sourceFingerprint: string; nativeVersion: string }[];
}
export function reportId(value: string | null): value is string {
  return !!value && /^[1-9]\d*$/.test(value) && BigInt(value) <= 9223372036854775807n;
}
export function financeReportPath(period: string, page = 0) {
  return reportId(period) && Number.isInteger(page) && page >= 0 && page <= 2147483647
    ? `/api/reports/finance/payments?${new URLSearchParams({ periodId: period, page: String(page), size: "20" })}` : undefined;
}
export interface ReportSource {
  payslipId: string; periodId: string; runId: string; runVersion: string;
  snapshotId: string; snapshotVersion: string; nativeVersion: string;
}
const sourceKeys = ["payslipId", "periodId", "runId", "runVersion", "snapshotId", "snapshotVersion", "nativeVersion"] as const;
export function financeReportDrilldown(source: ReportSource) {
  const identity = Object.fromEntries(sourceKeys.map(key => [key, source[key]]));
  return `/payroll?${new URLSearchParams({ workspace: "finance", report: "finance-payments", ...identity })}`;
}
export function parseFinanceReportSource(params: URLSearchParams): ReportSource | null | undefined {
  if (params.get("report") !== "finance-payments") return undefined;
  if (params.get("workspace") !== "finance") return null;
  const value = Object.fromEntries(sourceKeys.map(key => [key, params.get(key)]));
  if (!sourceKeys.filter(key => key !== "nativeVersion").every(key => reportId(value[key]))
    || !/^[a-f0-9]{64}$/.test(value.nativeVersion ?? "")) return null;
  return value as unknown as ReportSource;
}
export function matchesFinanceReportSource(expected: ReportSource, actual: object) {
  const row = actual as Record<string, unknown>;
  return [["payslipId", "id"], ["periodId", "period_id"], ["runId", "run_id"], ["runVersion", "run_version"],
    ["snapshotId", "snapshot_id"], ["snapshotVersion", "snapshot_version"], ["nativeVersion", "version"]]
    .every(([key, field]) => expected[key as keyof ReportSource] === String(row[field]));
}
export interface ReportMoney { state: "AVAILABLE" | "UNAVAILABLE"; amount: string | null }
export interface FinanceFacts {
  instructionRevisions: number; attempts: Record<string, number>; reconciliations: Record<string, number>;
  reconciledIncoming: string; reconciledReversals: string; unreconciledSuccesses: number;
  closeExceptionVersions: Record<string, number>; deliveryEvents: Record<string, number>; outstanding: ReportMoney;
}
export interface FinanceReportData {
  periodId: string; observedAt: string; businessDate: string; timezone: string; settingsRevision: string;
  totals: FinanceFacts & { payslips: number }; items: (FinanceFacts & Omit<ReportSource, "periodId"> & {
    employeeId: string; employeeCode: string; employeeName: string;
  })[]; total: number; page: number; size: number;
}
