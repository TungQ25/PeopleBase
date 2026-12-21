import { canReadPayrollReport, hasGrant, nonSelfScopes } from "../../routes/permissions.ts";
import type { EffectiveGrant } from "../../types";

export const reports = {
  attendance: { title: "Chấm công", source: "Kết quả ca hiện hành" },
  leave: { title: "Nghỉ phép", source: "Đơn và ca nghỉ có hiệu lực" },
  overtime: { title: "Tăng ca", source: "Đề nghị và xác nhận tăng ca" },
  payrollSummary: { title: "Tổng hợp lương", source: "Lần tính lương đã duyệt" },
  payrollBreakdown: { title: "Chi tiết lương", source: "Lần tính lương đã duyệt" },
} as const;

export type Kind = keyof typeof reports;
export type WorkKind = "attendance" | "leave" | "overtime";
export type PayrollKind = Exclude<Kind, WorkKind>;
export type ReportScope = "employee" | "period";

export function isPayroll(kind: Kind): kind is PayrollKind {
  return kind === "payrollSummary" || kind === "payrollBreakdown";
}

export function availableReports(grants: readonly EffectiveGrant[] | undefined) {
  return (Object.keys(reports) as Kind[]).filter((kind) => isPayroll(kind)
    ? canReadPayrollReport(grants) : hasGrant(grants, kind + ".view", nonSelfScopes));
}

export function positiveId(value: string) {
  return /^[1-9]\d*$/.test(value) && Number.isSafeInteger(Number(value)) ? Number(value) : null;
}

export function workRange(kind: WorkKind, from: string, to: string) {
  const dates = [from, to].map((value) => {
    if (!/^(?!0000)\d{4}-\d{2}-\d{2}$/.test(value)) return NaN;
    const parsed = new Date(value + "T00:00:00Z");
    return Number.isFinite(parsed.getTime()) && parsed.toISOString().slice(0, 10) === value ? parsed.getTime() : NaN;
  });
  const days = (dates[1] - dates[0]) / 86400000;
  return Number.isInteger(days) && days >= 0 && days < 31 && (kind !== "attendance" || to !== "9999-12-31");
}

export function reportAccessState(status?: number) {
  if (status === 401 || status === 403) return "restricted";
  if (status === 409) return "incomplete";
  return "unavailable";
}
