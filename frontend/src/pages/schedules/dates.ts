export function rangeForApi(from: string, last: string) {
  const count = (Date.parse(last) - Date.parse(from)) / 86400000 + 1;
  if (!Number.isInteger(count) || count < 1 || count > 366)
    throw Error("Chọn từ 1 đến 366 ngày.");
  const to = new Date(Date.parse(last) + 86400000).toISOString().slice(0, 10);
  if (to <= last) throw Error("Ngày kết thúc ngoài phạm vi hỗ trợ.");
  return { from, to };
}
export const diagnostics: Record<string, string> = {
  ASSIGNMENT_MISSING: "Chưa phân công lịch",
  ASSIGNMENT_AMBIGUOUS: "Trùng phân công",
  CYCLE_COVERAGE_MISSING: "Thiếu chu kỳ công cho lịch",
  CYCLE_COVERAGE_AMBIGUOUS: "Trùng chu kỳ công",
  OPEN_CONFIGURATION_ISSUE: "Cấu hình chưa xử lý",
  SHIFT_REVISION_MISSING: "Thiếu phiên bản ca",
  SHIFT_REVISION_AMBIGUOUS: "Trùng phiên bản ca",
  PENDING_SOURCE_RECONCILIATION: "Cần đối soát",
  STALE_SOURCE_RECONCILIATION: "Cần đối soát lại",
  APPROVED_SETTINGS_MISSING: "Thiếu cấu hình tổ chức",
  SETTINGS_AMBIGUOUS: "Trùng cấu hình tổ chức",
  CONFIGURED_PATTERN: "Theo lịch",
  SUNDAY_OFF: "Chủ nhật",
  PATTERN_OFF: "Nghỉ theo lịch",
  HOLIDAY: "Ngày nghỉ",
  PUBLIC_HOLIDAY: "Ngày lễ",
  COMPANY_DAY_OFF: "Công ty nghỉ",
};
