export const resolutions = {
  ACKNOWLEDGED_NO_ACTION: "Ghi nhận, không điều chỉnh",
  ACCEPT_AS_INCOMPLETE: "Chấp nhận thiếu lượt",
  ATTENDANCE_CORRECTION: "Xác nhận điều chỉnh công",
  MATCHED_TO_OVERTIME: "Đối chiếu với tăng ca đã duyệt",
};
export type Resolution = keyof typeof resolutions;
export type ReviewOption = {action: Resolution; allowed: boolean; blocker: string | null};

export function reviewAllowed(options: ReviewOption[] | undefined, action: Resolution) {
  return options?.some(option => option.action === action && option.allowed) === true;
}
