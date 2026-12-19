export const states: Record<string, string> = {
  DRAFT: "Nháp",
  PENDING_APPROVAL: "Chờ duyệt",
  APPROVED: "Đã duyệt",
  REJECTED: "Từ chối",
  CANCELLED: "Đã hủy",
  COMPLETED: "Hoàn tất",
};
export const types: Record<string, string> = {
  PAID: "Trả tiền",
  COMPENSATORY_LEAVE: "Nghỉ bù",
};
export type Row = {
  id: number;
  requestCode: string;
  firstDate: string;
  lastDate: string;
  status: string;
  confirmed: number;
  details: number;
  overdue: number;
  confirmedSeconds: number;
  requestedSeconds: number;
  approvedSeconds: number | null;
  canCancel: boolean;
};
export type Line = {
  id: number;
  workDate: string;
  timezone: string;
  dayContext: string;
  requestedStart: string;
  requestedEnd: string;
  approvedStart: string | null;
  approvedEnd: string | null;
  confirmedStart: string | null;
  confirmedEnd: string | null;
  confirmedSeconds: number | null;
  calculatedStart: string | null;
  calculatedEnd: string | null;
  confirmationStatus: string | null;
  deadline: string | null;
  lastVersion: number;
  currentVersion: number | null;
  confirmationId: number | null;
  calculationId: number | null;
  calculationException: string | null;
  stale: boolean;
  resignationConflict: boolean;
  effectiveType: string | null;
  requestedSeconds: number;
  approvedSeconds: number | null;
  calculatedSeconds: number | null;
  evidenceMatched: boolean;
  compensationState: string | null;
};
export type Order = {
  id: number;
  requestCode: string;
  requesterId: number;
  employeeId: number;
  reason: string;
  status: string;
  version: number;
  originalType: string;
  submittedAt: string | null;
  decidedAt: string | null;
  decidedBy: number | null;
  decisionReason: string | null;
  policyVersion: number;
  canCancel: boolean;
  canReview: boolean;
  details: Line[];
  issues: {
    id: number;
    source: string;
    code: string;
    reason: string;
    blocking: boolean;
    resolvedAt: string | null;
    detailId: number | null;
  }[];
};
export type Context = {
  employee: number;
  url: string;
  management: boolean;
  done: (notice: string) => void;
  close: () => void;
};

export const dayLabels: Record<string,string> = {
  NORMAL_WORKING_DAY: "Ngày làm việc",
  SCHEDULED_DAY_OFF: "Ngày nghỉ theo lịch",
  HOLIDAY: "Ngày lễ",
};

export const confirmationLabels: Record<string,string> = {
  PENDING_CONFIRMATION: "Chờ xác nhận",
  OVERDUE_CONFIRMATION: "Quá hạn xác nhận",
  CONFIRMATION_EXCEPTION: "Có ngoại lệ xác nhận",
  CONFIRMED: "Đã xác nhận",
  CONFIRMED_NO_OVERTIME: "Đã xác nhận không có tăng ca",
};

export function overtimeDuration(seconds?: number | null) {
  if (seconds == null) return "—";
  const hours = Math.floor(seconds/3600);
  const minutes = Math.floor(seconds%3600/60);
  const rest = Number((seconds%60).toFixed(6));
  return [hours ? `${hours} giờ` : "", minutes ? `${minutes} phút` : "",
    rest ? `${rest.toLocaleString("vi-VN",{ maximumFractionDigits:6 })} giây` : ""].filter(Boolean).join(" ") || "0 phút";
}
export type RequestInterval = { workDate: string; startTime: string; endTime: string };
export function timeSeconds(time: string) {
  const [hours, minutes, seconds = 0] = time.split(":").map(Number);
  return hours * 3600 + minutes * 60 + seconds;
}

export function checkLines(rows: RequestInterval[]) {
  for (const [i, r] of rows.entries()) {
    if (!r.workDate || !r.startTime || !r.endTime)
      throw Error("Nhập đầy đủ ngày và giờ ở dòng " + (i + 1));
    const start = timeSeconds(r.startTime), end = timeSeconds(r.endTime);
    if (start >= end)
      throw Error(
        "Giờ kết thúc phải sau giờ bắt đầu trong cùng ngày ở dòng " + (i + 1),
      );
    if (
      rows
        .slice(0, i)
        .some(
          (x) =>
            x.workDate === r.workDate &&
            timeSeconds(x.startTime) < end &&
            timeSeconds(x.endTime) > start,
        )
    )
      throw Error("Khoảng giờ trùng nhau ở dòng " + (i + 1));
  }
  return rows;
}
export function creditAction(
  delta: number,
  net: number,
  blocked: boolean,
  credit: boolean,
  adjust: boolean,
) {
  if (!delta || blocked) return null;
  if (delta < 0) return adjust ? "reconciliations" : null;
  return credit ? (net === 0 ? "credits" : "reconciliations") : null;
}
