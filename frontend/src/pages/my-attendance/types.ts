export interface Period { id: number; startDate: string; endDate: string; state: string }
export interface Shift { slot: string; scheduledShiftId: number | null; shiftRevisionId: number | null; startTime: string | null; endTime: string | null }
export interface Result {
  slot: string; requirement: string; completion: string; presence: string | null; coveringReason: string | null;
  inLogId: number | null; outLogId: number | null; effectiveCheckIn: string | null; effectiveCheckOut: string | null;
  lateSeconds: number | null; earlyLeaveSeconds: number | null; normalWorkingSeconds: number | null;
  lateViolation: boolean; earlyLeaveViolation: boolean;
}
export interface Match { logId: number; logRevisionId: number | null; eventType: string; eventAt: string; status: string; slot: string | null }
export interface Issue { id: number; code: string; blocking: boolean; state: string; details: string }
export interface Calculation { sourceType: string; id: number; revisionNo: number; timezone: string; current: boolean; results: Result[]; matches: Match[]; issues: Issue[] }
export interface Attendance { status: string; timezone: string; calculation: Calculation | null; lastAttempt: { status: string; pendingCode: string | null } | null; openBlockingIssues: Issue[] }
export interface Day {
  workDate: string; scheduleName: string | null; assignedFrom: string | null; sourceCorrectionId: number | null;
  shifts: Shift[]; contexts: string[]; diagnostics: string[]; attendance: Attendance | null;
  patternContext?: string;
}
export interface Overview {
  employeeId: number; businessDate: string; timezone: string; observedAt: string; from: string; to: string; periods: Period[];
  summary: { calculatedDays: number; unavailableDays: number; attendedShifts: number | null; normalWorkingSeconds: number | null; violationShifts: number | null; incompleteShifts: number | null };
  days: Day[]; today: Day;
}
export interface Readiness { ready: boolean; blockers: string[]; activeDeviceId: number | null }
export type CheckinEvent = "CHECK_IN" | "CHECK_OUT";
export interface CheckinReceipt {
  logId: number;
  eventType: CheckinEvent;
  eventAt: string;
  workDate: string;
  status: string;
}
