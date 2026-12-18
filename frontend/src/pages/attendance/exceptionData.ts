import { employeePath } from "./attendanceDayData";
import { resolutions, type Resolution, type ReviewOption } from "./rules";

export const issueNames: Record<string,string> = {
  INCOMPLETE: "Thiếu lượt",
  UNMATCHED: "Lượt chưa khớp ca",
  UNSCHEDULED_ATTENDANCE: "Chấm công ngoài lịch",
  LEAVE_ATTENDANCE_CONFLICT: "Trùng lịch nghỉ",
  PENDING_MISSING_ATTENDANCE: "Chờ xử lý đơn bổ sung",
  ATTENDANCE_CYCLE_CONFIGURATION_ISSUE: "Vướng cấu hình chu kỳ",
  PENDING_CORRECTION: "Chờ hiệu chỉnh",
  ATTENDANCE_CALCULATION_PENDING: "Chờ tính công",
};

export type Issue = {
  issueId: number;
  workDate: string;
  code: string;
  state: string;
  blocking: boolean;
  sourceType: string | null;
  runId: number | null;
  logId: number | null;
  shiftId: number | null;
  createdAt: string;
  resolution: Resolution | "SOURCE_RESOLVED" | null;
  resolvedAt: string | null;
};

export type ReviewContext = {
  history: {
    issue: Issue; createdById: number; resolvedById: number | null; resolutionReason: string | null;
    periodId: number | null; assignmentId: number | null; missingRequestId: number | null; leaveRequestId: number | null;
    overtimeMatchId: number | null; resolvingRunId: number | null;
  };
  timezone: string;
  periodId: number | null;
  periodState: string | null;
  verifiedOvertimeMatchId: number | null;
  options: ReviewOption[];
};

export function reviewPath(employee: number, issue: number, day: string) {
  return employeePath(employee) + "/exceptions/" + issue + "/review-context?" + new URLSearchParams({workDate:day});
}

export function resolutionText(resolution?: Issue["resolution"]) {
  return resolution === "SOURCE_RESOLVED" ? "Đã xử lý tại nguồn" : resolution ? resolutions[resolution] : "Chưa xử lý";
}
