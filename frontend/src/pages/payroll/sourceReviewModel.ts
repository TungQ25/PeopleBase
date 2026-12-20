export type Block = { blockers: string[] };

export type WorkShift = {
  slot: string;
  presence: string | null;
  reasonCode: string | null;
  standardMinutes: number;
  payableMinutes: number | null;
  attendanceResultId: number | null;
  acceptedIssueId: number | null;
  decisionId: number | null;
  lastRevision: number | null;
  leaveRequestId: number | null;
  leaveRevision: number | null;
};
export type WorkDay = Block & {
  workDate: string;
  scheduleId: number | null;
  calendarId: number | null;
  calendarRevision: number;
  attendancePeriodId: number | null;
  attendanceVersionId: number | null;
  attendanceVersionNo: number | null;
  sourceType: "BASE" | "CORRECTED" | null;
  standardMinutes: number | null;
  payableMinutes: number | null;
  shifts: WorkShift[];
};

export const sourceNames: Record<string, string> = {
  READY: "Đủ điều kiện làm nguồn",
  BLOCKED: "Đang chặn",
  EXCLUDED: "Loại khỏi nguồn lương",
  BEFORE_FIRST_LOCK: "Trước lần khóa đầu tiên",
  BEFORE_CUTOFF: "Trước mốc khóa lần đầu",
  MISSED_CUTOFF: "Quá mốc khóa lần đầu",
  UNKNOWN: "Chưa xác minh",
  BASE: "Phiên chốt gốc",
  CORRECTED: "Phiên công đã hiệu chỉnh",
  MORNING_SHIFT: "Ca sáng",
  AFTERNOON_SHIFT: "Ca chiều",
  INCOMPLETE: "Thiếu lượt chấm công",
  COMPLETE: "Công đầy đủ",
  ATTENDED: "Có mặt",
  ABSENT: "Vắng mặt",
  NOT_REQUIRED: "Không yêu cầu chấm công",
  HOLIDAY: "Ngày lễ/nghỉ theo lịch",
  UNPAID_LEAVE: "Nghỉ không lương",
  ANNUAL_LEAVE: "Nghỉ phép năm",
  COMPENSATORY_LEAVE: "Nghỉ bù",
  TEMPORARY_INACTIVE: "Tạm ngưng làm việc",
  ACCEPTED_INCOMPLETE: "Đã có quyết định phút công",
  WORK_CREDIT_DECISION_REQUIRED: "Cần quyết định phút công",
  UNRESOLVED_INCOMPLETE: "Công thiếu lượt chưa được giải quyết",
  MISSING_FINALIZED_ATTENDANCE: "Thiếu nguồn công đã chốt",
  ATTENDANCE_SCHEDULE_MISMATCH: "Nguồn công và lịch áp dụng chưa khớp",
  LEAVE_CONFLICT_OR_HISTORY: "Thiếu hoặc xung đột lịch sử nghỉ phép",
  ASSIGNMENT_MISSING: "Thiếu lịch làm việc",
  MISSING_PLAN_ASSIGNMENT: "Thiếu phân bổ kế hoạch lương",
  MISSING_PRIMARY_CONTRACT: "Thiếu hợp đồng chính",
  MISSING_EMPLOYMENT_CONTEXT: "Thiếu căn cứ tham gia kỳ lương",
  PAYROLL_CALCULATION_BLOCKING: "Còn điều kiện chặn tính lương",
  PAID: "Trả tiền OT",
  PAID_GRANT: "Đã có nguồn trả tiền",
  NO_OVERTIME: "Không phát sinh OT",
  CONFIRMED_NO_OVERTIME: "Xác nhận không phát sinh OT",
  CONFIRMED: "Đã xác nhận",
  CONFIRMED_ACTUAL: "Đã xác nhận thực tế",
  OT_PENDING_CONFIRMATION: "Thiếu xác nhận thực tế",
  OT_PAID_POSTING_MISSING: "Chưa chuẩn bị nguồn trả tiền",
  OT_PAID_POSTING_REVERSED: "Nguồn trả tiền đã đảo",
  OT_ALREADY_CLAIMED: "Nguồn đã được sử dụng",
  OT_CLAIM_SOURCE_CHANGED: "Nguồn đã dùng có thay đổi",
  OT_NO_ELIGIBLE_PAID_SOURCE: "Chưa có nguồn OT đủ điều kiện hưởng tiền",
  OT_ACTUAL_HOURS_ZERO: "Giờ làm việc thông thường thực tế bằng 0",
  OT_ACTUAL_HOURS_UNRESOLVED: "Chưa xác minh được giờ làm việc thực tế",
  OT_BASIS_COMPONENT_MISSING: "Thiếu mức hưởng của khoản làm căn cứ",
  KPI_BLOCKING_SOURCE_ISSUE: "Nguồn thưởng còn vấn đề chặn",
  KPI_MISSED_CUTOFF: "Nguồn thưởng đến từ mốc khóa lần đầu trở đi",
  KPI_CUTOFF_UNKNOWN: "Chưa xác minh mốc khóa đầu vào lần đầu",
  KPI_SOURCE_MISMATCH: "Nguồn thưởng không khớp phiên đã duyệt",
  KPI_INVALID_APPROVAL_TRACE: "Chưa xác minh được quyết định duyệt thưởng",
  KPI_INVALID_APPROVED_AMOUNT: "Số thưởng đã duyệt không hợp lệ",
  KPI_RESIGNED_REVIEW: "Nhân viên nghỉ việc cần đối chiếu nguồn ngoài kỳ lương",
  KPI_STALE_REVIEW: "Nguồn gắn với phiên đánh giá đã thay đổi",
  KPI_DUPLICATE_AWARD: "Trùng nguồn thưởng đã duyệt",
  KPI_ALREADY_CLAIMED: "Nguồn thưởng đã được sử dụng",
  KPI_CLAIM_SOURCE_CHANGED: "Nguồn thưởng đã sử dụng có thay đổi",
};
export const sourceName = (value: string | null) => value == null ? "—" : sourceNames[value] ?? value;
export const sourceReasons = (items: string[]) => items.map(sourceName).join(" · ");
export const sourceMinutes = (value: number | null) => value == null ? "Chưa xác định" : value + " phút";

export function canReviewWorkDecision(day: WorkDay, shift: WorkShift) {
  return (day.sourceType === "BASE" || day.sourceType === "CORRECTED")
    && day.attendanceVersionId != null
    && shift.presence === "INCOMPLETE"
    && shift.acceptedIssueId != null
    && shift.attendanceResultId != null
    && shift.lastRevision != null
    && day.blockers.every((code) => code === "WORK_CREDIT_DECISION_REQUIRED");
}

export function decisionNumber(value: string, min: number, max: number) {
  const result = Number(value);
  if (!/^\d+$/.test(value) || !Number.isSafeInteger(result) || result < min || result > max) {
    throw Error(`Nhập số nguyên từ ${min} đến ${max}.`);
  }
  return result;
}

export function sourceMoney(value: string | number | null) {
  if (value == null) return "Chưa xác định";
  if (typeof value === "number" && Math.abs(value) > Number.MAX_SAFE_INTEGER / 100 && !Number.isSafeInteger(value)) {
    return "Ngoài giới hạn hiển thị chính xác";
  }
  if (typeof value === "number" && Math.abs(value) > Number.MAX_SAFE_INTEGER) {
    return "Ngoài giới hạn hiển thị chính xác";
  }
  const match = /^(-?)(\d+)(?:\.(\d+))?$/.exec(String(value));
  if (!match) return "Chưa xác định";
  const [, sign, integer, fraction] = match;
  return sign + BigInt(integer).toLocaleString("vi-VN") + (fraction ? "," + fraction : "") + " ₫";
}

export function exactOvertimeSource(
  source: { detailId: number; requestId: number; version: number | null },
  preview: { detailId: number; requestId: number; confirmationVersion: number | null },
) {
  return source.version != null && preview.confirmationVersion === source.version
    && preview.detailId === source.detailId && preview.requestId === source.requestId;
}
