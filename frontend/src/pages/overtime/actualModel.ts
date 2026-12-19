import { eventTime } from "../my-attendance/format";

export type ActualTarget = { employeeId: number; requestId: number; detailId: number };
export type Interval = { start: string; end: string };
type Calculation = { id: number; interval: Interval | null; seconds: number | null; stale: boolean;
  evidenceMatched: boolean; evidence: Interval | null; outsideSeconds: number | null; exceptionCode: string | null };
export type ActualLine = { requestId: number; requestCode: string; detailId: number; detailNo: number; workDate: string;
  timezone: string; status: string; approved: Interval; calculation: Calculation | null; deadline: string;
  lastVersion: number; currentVersion: number | null };
export type QueueRow = { employee: { id: number; name: string | null; code: string | null }; line: ActualLine };

export const intervalText = (interval: Interval | null | undefined, zone: string) => interval ?
  eventTime(interval.start,zone) + " – " + eventTime(interval.end,zone) : "—";
export const sourceText = (line: ActualLine) => line.calculation?.evidence ? intervalText(line.calculation.evidence,line.timezone) :
  line.calculation?.evidenceMatched ? "Có cặp chấm công" : line.calculation ? "Chưa có cặp hợp lệ" : "Chưa tính";
export const beneficiary = (row: QueueRow) => [row.employee.name,row.employee.code].filter(Boolean).join(" · ") || `Nhân viên #${row.employee.id}`;
