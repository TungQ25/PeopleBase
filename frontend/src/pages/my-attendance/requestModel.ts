import { label } from "./format";

export const requestTypes = {
  MISSING_ATTENDANCE: "Bổ sung chấm công",
  DEVICE_CHANGE: "Đổi thiết bị",
};
export type RequestType = keyof typeof requestTypes;
export type RequestRow = {
  requestId: number;
  type: RequestType;
  workDate: string | null;
  slot: string | null;
  eventType: string | null;
  createdAt: string;
  submittedAt: string | null;
  approvalStatus: string;
  applicationStatus: "NOT_APPLIED" | "PENDING_APPLICATION" | "AWAITING_REOPEN" | "APPLIED";
  version: number;
  canWithdraw: boolean;
  canSubmit: boolean;
  canCancel: boolean;
};

export function approvalText(row: RequestRow) {
  if (row.approvalStatus === "PENDING") return "Chờ duyệt";
  if (row.approvalStatus === "CANCELLED" && row.type === "MISSING_ATTENDANCE") return "Đã rút";
  return label(row.approvalStatus);
}

export function applicationText(row: RequestRow) {
  switch (row.applicationStatus) {
    case "APPLIED": return row.type === "DEVICE_CHANGE" ? "Đã đổi thiết bị" : "Đã ghi lượt";
    case "AWAITING_REOPEN": return "Chờ mở lại kỳ";
    case "PENDING_APPLICATION": return "Chờ áp dụng";
    case "NOT_APPLIED": return "Chưa áp dụng";
    default: return "Chưa rõ kết quả";
  }
}
