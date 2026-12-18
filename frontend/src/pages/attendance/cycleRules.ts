import type { Cycle, CycleInclusion } from "./periodRules";

export function checkCycleRange(from: string, to: string | null) {
  if (!from || (to && to <= from)) {
    throw new Error("Ngày kết thúc hiệu lực phải sau ngày bắt đầu.");
  }
}

export function readCycleRule(values: Record<string, string>) {
  const code = values.code.trim();
  if (!code) throw new Error("Cần nhập mã chu kỳ.");
  const startDay = Number(values.startDay);
  const endDay = values.endDay ? Number(values.endDay) : null;
  const endMonthOffset = Number(values.endMonthOffset);
  if (endMonthOffset === 0 && endDay !== null && endDay < startDay) {
    throw new Error("Ngày kết thúc cùng tháng phải từ ngày bắt đầu trở đi.");
  }
  return { code, startDay, endDay, endMonthOffset };
}

export function checkInclusions(
  from: string,
  to: string | null,
  inclusions: Omit<CycleInclusion, "id">[],
) {
  checkCycleRange(from, to);
  const sorted = [...inclusions].sort((a, b) => a.scheduleId - b.scheduleId ||
    a.effectiveFrom.localeCompare(b.effectiveFrom));
  for (const [index, item] of sorted.entries()) {
    checkCycleRange(item.effectiveFrom, item.effectiveTo);
    if (!Number.isSafeInteger(item.scheduleId) || item.scheduleId <= 0) {
      throw new Error("Chọn phiên bản lịch làm việc hoặc nhập ID hợp lệ.");
    }
    if (item.effectiveFrom < from || (to && (!item.effectiveTo || item.effectiveTo > to))) {
      throw new Error("Hiệu lực của lịch áp dụng phải nằm trong hiệu lực chu kỳ.");
    }
    const previous = sorted[index - 1];
    if (previous?.scheduleId === item.scheduleId &&
        (!previous.effectiveTo || item.effectiveFrom < previous.effectiveTo)) {
      throw new Error("Cùng một phiên bản lịch có các khoảng áp dụng chồng nhau.");
    }
  }
}

export function describeCycleRule(cycle: Cycle) {
  const month = cycle.endMonthOffset === 1 ? "tháng sau" : "cùng tháng";
  const end = cycle.endDay === null
    ? (cycle.endMonthOffset === 1 ? "cuối tháng sau" : "cuối tháng")
    : "ngày " + cycle.endDay + " " + month;
  return "Ngày " + cycle.startDay + " đến " + end;
}
