export function rangeForApi(from: string, last: string) {
  const count = (Date.parse(last) - Date.parse(from)) / 86400000 + 1;
  if (!Number.isInteger(count))
    throw Error("Nhập đủ hai ngày theo DD/MM/YYYY.");
  if (count < 1) throw Error("Đến hết ngày phải bằng hoặc sau Từ ngày.");
  if (count > 366) throw Error("Khoảng xem lịch tối đa là 366 ngày.");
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

export function validateShift(v: Record<string, string>) {
  if (v.effectiveTo && v.effectiveTo <= v.effectiveFrom)
    throw Error("Ngày kết thúc hiệu lực phải sau ngày bắt đầu hiệu lực.");
  const fields = [
    v.startTime,
    v.endTime,
    v.checkinFrom,
    v.checkinTo,
    v.checkoutFrom,
    v.checkoutTo,
  ];
  if (fields.some((value) => value === "24:00"))
    throw Error("24:00 nằm ngoài ngày hiện tại. Chọn giờ từ 00:00 đến 23:59.");
  // Existing revisions can include seconds and up to six fractional digits.
  const time = (value: string) => {
    const [clock, fraction = ""] = value.split(".");
    const withSeconds = clock.length === 5 ? clock + ":00" : clock;
    return withSeconds + "." + fraction.padEnd(6, "0");
  };
  if (time(v.endTime) <= time(v.startTime))
    throw Error(
      "Kết thúc ca phải sau " +
        v.startTime.slice(0, 5) +
        ". Ca qua đêm chưa được hỗ trợ.",
    );
  for (const [label, lower, upper, anchor] of [
    ["vào", v.checkinFrom, v.checkinTo, v.startTime],
    ["ra", v.checkoutFrom, v.checkoutTo, v.endTime],
  ]) {
    if (time(lower) >= time(upper))
      throw Error(
        "Giờ nhận " + label + " đến phải sau " + lower.slice(0, 5) + ".",
      );
    if (time(lower) > time(anchor) || time(upper) < time(anchor))
      throw Error(
        "Khoảng nhận giờ " +
          label +
          " phải bao gồm giờ " +
          (label === "vào" ? "bắt đầu" : "kết thúc") +
          " ca (" +
          anchor.slice(0, 5) +
          ").",
      );
  }
}
