import { attendanceResult, date, label } from "../pages/my-attendance/format.ts";
import type { Overview } from "../pages/my-attendance/types";
import { overtimeDuration } from "../pages/overtime/model.ts";

export function todayAttendance(overview: Overview) {
  const { attendance } = overview.today;
  const calculated = attendance?.status === "CALCULATED" && attendance.calculation?.current;
  const shifts = calculated ? attendance.calculation?.results.map(result => {
    const status = result.requirement === "NOT_REQUIRED"
      ? label(result.requirement)
      : [label(result.requirement), label(result.completion), result.presence && attendanceResult(result.presence)]
          .filter(Boolean).join(" / ");
    return `${label(result.slot)} ${status}`;
  }) : [];
  return {
    value: attendance ? label(attendance.status) : "Chưa có kết quả",
    detail: [date(overview.businessDate), ...(shifts ?? [])].join(" · "),
  };
}

export function confirmedOvertime(confirmedIntervals: number, confirmedSeconds: number) {
  if (!Number.isInteger(confirmedIntervals) || confirmedIntervals < 0 ||
      !Number.isFinite(confirmedSeconds) || confirmedSeconds < 0) return undefined;
  return confirmedIntervals > 0 ? overtimeDuration(confirmedSeconds) : "Chưa có xác nhận";
}
