export const cycleStates = ["DRAFT", "OPEN", "EVALUATING", "FINALIZED", "ARCHIVED"] as const;
export const scoringMethods = ["HIGHER_IS_BETTER", "LOWER_IS_BETTER", "BINARY", "MANUAL"] as const;
export const units = ["NUMBER", "PERCENT", "CURRENCY", "COUNT", "DAYS", "HOURS", "MINUTES"] as const;
export const aggregations = ["LATEST_VALUE", "SUM_VERIFIED_EVENTS", "MANUAL"] as const;
export const sources = ["NONE", "ATTENDANCE", "LEAVE", "OVERTIME"] as const;
export function nextCycleState(status: string) {
  const index = cycleStates.findIndex(s => s === status);
  return index < 0 ? undefined : cycleStates[index + 1];
}
export function monthBoundaries(year: number, month: number) {
  if (!Number.isInteger(year) || year < 1 || year > 9998 || !Number.isInteger(month) || month < 1 || month > 12) return null;
  const first = `${String(year).padStart(4,"0")}-${String(month).padStart(2,"0")}-01`;
  const date = new Date(first + "T00:00:00Z"); date.setUTCMonth(date.getUTCMonth() + 1); date.setUTCDate(0);
  return [first, date.toISOString().slice(0, 10)];
}
export function deadlineInstant(value: string) { return value ? new Date(value + "+07:00").toISOString() : null; }
export function localDeadline(value: string | null) { return value ? new Date(Date.parse(value) + 7 * 3600000).toISOString().slice(0,16) : ""; }
export function needsReload(status: number) { return status === 0 || status === 408 || status === 409 || status >= 500; }
export const kpiLabels: Record<string,string> = {
  DRAFT:"Bản nháp", OPEN:"Đang mở", EVALUATING:"Đang đánh giá", FINALIZED:"Đã chốt", ARCHIVED:"Lưu trữ",
  ACTIVE:"Đang sử dụng", INACTIVE:"Ngừng sử dụng", HIGHER_IS_BETTER:"Càng cao càng tốt", LOWER_IS_BETTER:"Càng thấp càng tốt",
  BINARY:"Đạt / Không đạt", MANUAL:"Thủ công", LATEST_VALUE:"Giá trị mới nhất", SUM_VERIFIED_EVENTS:"Tổng sự kiện đã xác minh",
  NUMBER:"Số", PERCENT:"Phần trăm", CURRENCY:"Tiền tệ", COUNT:"Số lượng", DAYS:"Ngày", HOURS:"Giờ", MINUTES:"Phút",
  NONE:"Không dùng nguồn hệ thống", ATTENDANCE:"Chấm công", LEAVE:"Nghỉ phép", OVERTIME:"Làm thêm giờ",
};
