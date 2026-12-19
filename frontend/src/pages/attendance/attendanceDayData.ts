import type { Employee } from "./dailyAttendanceData";
import { label } from "../my-attendance/format";

export type Page<T> = { items: T[]; total: number; page: number; size: number };
export type WorkSelection = { employee: Employee; day: string; slot?: string };
export type LogVersion = {
  revisionId: number | null;
  revisionNo: number;
  eventAt: string;
  previousEventAt: string | null;
  voided: boolean;
  actorId: number | null;
  recordedAt: string;
  reason: string | null;
  evidenceAssetId: number | null;
  workDate: string;
  timezone: string;
};
export type Log = {
  logId: number;
  workDate: string;
  source: string;
  eventType: string;
  status: string;
  missingRequestId: number | null;
  effective: LogVersion;
};
export type LogHistory = {
  source: string;
  eventType: string;
  missingRequestId: number | null;
  raw: LogVersion;
  effective: LogVersion;
  revisions: Page<LogVersion>;
};
export type Match = {logId: number; logRevisionId: number | null; status: string; slot: string | null};
export type ShiftResult = {
  effectiveCheckIn: string | null;
  effectiveCheckOut: string | null;
  inLogId: number | null;
  outLogId: number | null;
  normalWorkingSeconds: number | null;
  lateSeconds: number;
  earlyLeaveSeconds: number;
  lateViolation: boolean;
  earlyLeaveViolation: boolean;
  slot: string;
  requirement: string;
  completion: string;
  presence: string;
};
export type ManagementShift = {slot: string; start: string | null; end: string | null; lateGrace: number | null; earlyGrace: number | null};
export type ManagementDay = {
  workDate: string;
  businessDate: string;
  timezone: string;
  scheduleName: string | null;
  period: {id: number; state: string; finalizedVersion: number | null} | null;
  shifts: ManagementShift[];
  resultStatus: string;
  calculation: {
    id: number; sourceType: string; revisionNo: number; actorId: number; timezone: string; calculatedAt: string; reason: string;
    matches: Match[]; results: ShiftResult[];
  } | null;
  openBlockingIssues: {id: number; code: string}[];
  evidenceRequired: boolean;
  canCreate: boolean;
  canEdit: boolean;
  canVoid: boolean;
  incompleteIssues: Record<string,number>;
};

export function employeePath(id: number) { return "/api/attendance/employees/" + id; }
export function managementDayPath(id: number, day: string) {
  return employeePath(id) + "/management-day?" + new URLSearchParams({workDate: day});
}
export function periodText(day: ManagementDay) {
  return day.period ? `#${day.period.id} · ${label(day.period.state)}` : "Chưa có kỳ công";
}
export function eventInstant(day: string, time: string, timezone: string) {
  const local = Date.parse(day + "T" + time + ":00Z");
  if (!Number.isFinite(local)) throw new Error("Ngày hoặc giờ chấm công không hợp lệ.");
  const clock = new Intl.DateTimeFormat("en-GB", {timeZone: timezone, timeZoneName: "longOffset"});
  const offsets = new Set([-86400000, 0, 86400000].map(delta =>
    clock.formatToParts(local + delta).find(part => part.type === "timeZoneName")?.value.replace("GMT","") || "+00:00"));
  const format = new Intl.DateTimeFormat("en-GB", {
    timeZone: timezone, year:"numeric", month:"2-digit", day:"2-digit", hour:"2-digit", minute:"2-digit", hourCycle:"h23",
  });
  const candidates = [...offsets].map(offset => new Date(day + "T" + time + ":00" + offset)).filter(candidate => {
    if (!Number.isFinite(+candidate)) return false;
    const parts = Object.fromEntries(format.formatToParts(candidate).map(part=>[part.type,part.value]));
    return `${parts.year.padStart(4,"0")}-${parts.month}-${parts.day} ${parts.hour}:${parts.minute}` === day + " " + time;
  });
  if (candidates.length !== 1) throw new Error("Giờ chấm công không xác định duy nhất trong múi giờ nghiệp vụ.");
  return candidates[0].toISOString();
}
