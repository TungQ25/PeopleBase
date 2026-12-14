export const resolutions = {
  ACKNOWLEDGED_NO_ACTION: "Ghi nhận, không điều chỉnh",
  ACCEPT_AS_INCOMPLETE: "Chấp nhận thiếu lượt",
  ATTENDANCE_CORRECTION: "Xác nhận điều chỉnh công",
  MATCHED_TO_OVERTIME: "Đối chiếu với tăng ca đã duyệt",
};
export type Resolution = keyof typeof resolutions;
export function reviewOptions(issue: {
  code: string;
  blocking: boolean;
  state: string;
}): Resolution[] {
  if (issue.state !== "OPEN" || !issue.blocking) return [];
  switch (issue.code) {
    case "INCOMPLETE":
      return ["ACCEPT_AS_INCOMPLETE"];
    case "LEAVE_ATTENDANCE_CONFLICT":
      return ["ATTENDANCE_CORRECTION"];
    case "UNMATCHED":
    case "UNSCHEDULED_ATTENDANCE":
      return [
        "ACKNOWLEDGED_NO_ACTION",
        "ATTENDANCE_CORRECTION",
        "MATCHED_TO_OVERTIME",
      ];
    default:
      return [];
  }
}
