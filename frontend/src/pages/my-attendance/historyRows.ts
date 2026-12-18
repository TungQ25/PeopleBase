import { date, label } from "./format.ts";
import type { Day, Overview, Result, Shift } from "./types.ts";

export interface HistoryRow { day: Day; shift: Shift; result?: Result }
export const shiftSlots = ["MORNING_SHIFT", "AFTERNOON_SHIFT"] as const;
export const historyPageSize = 6;

export function historyRowKey({ day, shift }: HistoryRow) {
  return day.workDate + "/" + shift.slot;
}

export function recordedShiftSeconds(result?: Result) {
  return result?.completion === "INCOMPLETE" ? null : result?.normalWorkingSeconds ?? null;
}

function searchText(text: string) {
  return text.toLocaleLowerCase("vi").normalize("NFD").replace(/\p{Mark}/gu, "").replace(/đ/g, "d");
}

export function historyRows(data: Pick<Overview, "days" | "businessDate">, filters: {
  search: string; slot: string; status: string;
}): HistoryRow[] {
  const query = searchText(filters.search.trim());
  return data.days.filter(day => day.workDate <= data.businessDate)
    .flatMap(day => day.shifts.map(shift => ({
      day, shift, result: day.attendance?.calculation?.results.find(result => result.slot === shift.slot),
    })))
    .filter(({ day, shift, result }) => {
      if (filters.slot && shift.slot !== filters.slot) return false;
      if (query && ![date(day.workDate), day.workDate, label(shift.slot)].some(text => searchText(text).includes(query))) {
        return false;
      }
      const statuses = [day.attendance?.status, result?.completion, result?.presence, result?.requirement,
        result?.lateViolation ? "LATE" : undefined, result?.earlyLeaveViolation ? "EARLY_LEAVE" : undefined];
      return !filters.status || statuses.includes(filters.status);
    })
    .sort((a, b) => b.day.workDate.localeCompare(a.day.workDate) ||
      Number(b.shift.slot === "MORNING_SHIFT") - Number(a.shift.slot === "MORNING_SHIFT"));
}
