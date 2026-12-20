import type { Detail, Version } from "./Slip";

export type DisplayDocument = { payslipId: number; revision: number; operation: string; recordedAt: string };
export type ManagedVersion = { version: Version; latestDocument: DisplayDocument | null; settlement: Detail["settlement"] };
export type ManagementDetail = {
  payslip: Detail;
  salarySegments: (Detail["salarySegments"][number] & { monthlySalary: number | null })[];
  latestDocument: DisplayDocument | null;
  publicationReadiness: string;
};

export const readinessLabels: Record<string, string> = {
  UNAPPROVED: "Cần phiên tính đã duyệt",
  NOT_SELECTED: "Cần phiên tính được chọn của kỳ",
  MISSING_PERMISSION: "Cần quyền phát hành trong phạm vi nhân viên",
  ALREADY_PUBLISHED: "Phiếu đang có bản phát hành",
  READY: "Đạt điều kiện kiểm tra trước phát hành",
};

export const settlementLabels: Record<string, string> = {
  UNPAID: "Chưa chi trả", PARTIALLY_PAID: "Đã chi một phần", PAID: "Đã chi trả",
  OUTSTANDING: "Còn phải trả", OVERDUE: "Quá hạn", SETTLED: "Đã tất toán",
};

export function publicationLabel(row: Pick<ManagedVersion, "version" | "latestDocument">) {
  switch (row.latestDocument?.operation) {
    case "PUBLISH": return "Đã phát hành";
    case "REPLACE": return "Đã thay bản phát hành";
    case "WITHDRAW": return "Đã thu hồi";
    case undefined:
      if (!row.version.complete) return "Thiếu căn cứ";
      return row.version.runStatus === "APPROVED" ? "Chưa phát hành" : "Phiếu nội bộ";
    default: return "Chưa xác minh trạng thái tài liệu";
  }
}

export function samePayslip(summary: Version, current: Version) {
  return current.periodId === summary.periodId && current.employeeId === summary.employeeId
    && current.payslipId === summary.payslipId && current.runId === summary.runId
    && current.runVersion === summary.runVersion && current.snapshotVersion === summary.snapshotVersion
    && current.runStatus === summary.runStatus && current.selected === summary.selected && current.complete === summary.complete;
}
