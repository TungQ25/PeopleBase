export type ReportWindow = { employeeId: number; from: string; to: string; observedAt: string };
export type WorkRange = Omit<ReportWindow, "observedAt">;

export interface AttendanceShift {
  slot: string;
  requirement: string;
  completion: string;
  presence: string | null;
  normalWorkingSeconds: number | null;
  lateViolation: boolean;
  earlyLeaveViolation: boolean;
}

export interface AttendanceIssue {
  id: number;
  code: string;
  blocking: boolean;
  state: string;
}

export interface AttendanceDay {
  workDate: string;
  status: string;
  openBlockingIssues: AttendanceIssue[];
  calculation: null | {
    id: number;
    revisionNo: number;
    sourceType: "BASE" | "CORRECTED";
    sourceRevisionNo: number;
    results: AttendanceShift[];
    issues: AttendanceIssue[];
    resolvedIssueIds: number[];
  };
}

export interface LeaveSlot {
  date: string;
  unit: string;
}

export interface LeaveReport {
  window: ReportWindow;
  effectiveSlots: number;
  requests: { code: string; version: number; status: string; type: string; requested: LeaveSlot[]; effective: LeaveSlot[] }[];
}

export interface OvertimeAmounts {
  requestedSeconds: number | null;
  approvedSeconds: number | null;
  confirmedSeconds: number | null;
}

export interface OvertimeLine extends OvertimeAmounts {
  date: string;
  requestedStart: string;
  requestedEnd: string;
  approvedStart: string | null;
  approvedEnd: string | null;
  status: string | null;
  confirmationVersion: number | null;
  outcome: string | null;
  needsReview: boolean;
}

export interface OvertimeRequest extends OvertimeAmounts {
  code: string;
  version: number;
  status: string;
  details: OvertimeLine[];
}

export interface OvertimeReport extends OvertimeAmounts {
  window: ReportWindow;
  confirmedLines: number;
  otherLines: number;
  requests: OvertimeRequest[];
}

export function matchesWorkWindow(result: ReportWindow | undefined, expected: WorkRange) {
  return Boolean(result && result.employeeId === expected.employeeId && result.from === expected.from
    && result.to === expected.to && Number.isFinite(Date.parse(result.observedAt)));
}

export function attendanceCounts(shifts: readonly AttendanceShift[]) {
  return {
    calculated: shifts.length,
    attended: shifts.filter(s => s.requirement === "REQUIRED" && s.completion === "COMPLETE" && s.presence === "ATTENDED").length,
    incomplete: shifts.filter(s => s.completion === "INCOMPLETE").length,
    excused: shifts.filter(s => s.completion !== "INCOMPLETE" && s.presence === "EXCUSED_LEAVE").length,
  };
}

export function leaveDays(slots: readonly LeaveSlot[]) {
  const weights: Record<string, number> = { DAY: 1, MORNING_SHIFT: 0.5, AFTERNOON_SHIFT: 0.5 };
  return slots.some(slot => !Object.hasOwn(weights, slot.unit))
    ? null : slots.reduce((days, slot) => days + weights[slot.unit], 0);
}

export const reportNumber = (number: number) => number.toLocaleString("vi-VN", { maximumFractionDigits: 2 });
export const reportMinutes = (seconds: number | null) => seconds == null ? "—" : reportNumber(seconds / 60);

export function reportDuration(seconds: number | null) {
  if (seconds == null) return "Chưa có dữ liệu";
  // Round once in minutes, then split so a rounded 60 minutes carries to the next hour.
  const hundredths = Math.round(seconds * 100 / 60);
  const hours = Math.floor(hundredths / 6000);
  const minutes = (hundredths % 6000) / 100;
  return hours ? `${reportNumber(hours)} giờ ${reportNumber(minutes)} phút` : `${reportNumber(minutes)} phút`;
}
