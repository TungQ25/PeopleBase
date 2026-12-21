import type { Detail, Version } from "../payroll/Slip";

export type ReportHeader = {
  periodId: number;
  periodCode: string;
  month: string;
  runId: number;
  runVersion: number;
  snapshotVersion: number;
  currency: string;
};

export type Component = { component: string; direction: string; amount: number };
export type Totals = Pick<Version, "gross" | "deductions" | "net"> & { outstanding: number };
export type Deductions = Detail["confirmedDeductions"];
export type ReportEmployee = Totals & {
  employeeId: number;
  employeeCode: string;
  payslipId: number;
  settlementStatus: string;
  components: Component[];
  confirmedDeductions: Deductions;
};

export function sameReportRun(expected: ReportHeader, current: ReportHeader) {
  return expected.periodId === current.periodId && expected.runId === current.runId
    && expected.runVersion === current.runVersion && expected.snapshotVersion === current.snapshotVersion
    && expected.currency === current.currency;
}

export function matchesReportPayslip(header: ReportHeader, row: ReportEmployee, version: Version) {
  return version.selected && version.complete && version.runStatus === "APPROVED"
    && version.periodId === header.periodId && version.runId === header.runId
    && version.runVersion === header.runVersion && version.snapshotVersion === header.snapshotVersion
    && version.employeeId === row.employeeId && version.payslipId === row.payslipId;
}
