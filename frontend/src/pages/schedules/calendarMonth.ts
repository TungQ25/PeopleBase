export function calendarMonth(month: string) {
  const from = month + "-01";
  const first = new Date(from + "T00:00:00Z");
  const last = new Date(first);
  last.setUTCMonth(first.getUTCMonth() + 1, 0);
  const blanks = (first.getUTCDay() + 6) % 7;
  const length = last.getUTCDate();
  const weeks = Array.from({ length: Math.ceil((blanks + length) / 7) }, (_, week) =>
    Array.from({ length: 7 }, (_, column) => {
      const day = week * 7 + column - blanks + 1;
      return day >= 1 && day <= length ? month + "-" + String(day).padStart(2, "0") : null;
    }),
  );
  return { from, to: last.toISOString().slice(0, 10), weeks };
}

export function adjacentMonth(month: string, delta: -1 | 1) {
  const date = new Date(month + "-01T00:00:00Z");
  date.setUTCMonth(date.getUTCMonth() + delta);
  return date.getUTCFullYear() >= 1 && date.getUTCFullYear() <= 9999
    ? date.toISOString().slice(0, 7)
    : month;
}
export const holidayTypes = { PUBLIC_HOLIDAY: "Ngày lễ", COMPANY_DAY_OFF: "Công ty nghỉ" };
