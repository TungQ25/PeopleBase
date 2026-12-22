export const root = "/api/payroll/";
export const names: Record<string, string> = {
  BASE_SALARY: "Lương cơ bản",
  MEAL_ALLOWANCE: "Ăn ca",
  TRANSPORT_ALLOWANCE: "Đi lại",
  PHONE_ALLOWANCE: "Điện thoại",
  POSITION_ALLOWANCE: "Chức vụ",
  OVERTIME_PAY: "Tiền tăng ca",
  KPI_BONUS: "Thưởng KPI",
  PROJECT_BONUS: "Thưởng dự án",
  OTHER_EARNINGS: "Thu nhập khác",
  EMPLOYEE_INSURANCE: "Bảo hiểm nhân viên",
  PERSONAL_INCOME_TAX: "Thuế thu nhập cá nhân",
  ADVANCE_RECOVERY: "Thu hồi tạm ứng",
  OTHER_DEDUCTIONS: "Khấu trừ khác",
};
export const methods: Record<string, string> = {
  PRORATE_BY_PAYABLE_MINUTES: "Theo phút công được hưởng",
  PER_ATTENDED_DAY: "Theo ngày đi làm đủ điều kiện",
  FIXED_MONTHLY: "Cố định theo tháng",
  EFFECTIVE_DATED_PRORATE: "Phân bổ theo hiệu lực",
  CONFIRMED_OT_RATE: "Theo tăng ca đã xác nhận",
  APPROVED_ONE_TIME: "Khoản một lần đã duyệt",
  CONFIRMED_EXTERNAL_AMOUNT: "Số tiền xác nhận từ bên ngoài",
  APPROVED_AMOUNT: "Theo số tiền đã duyệt",
};
export function validatePeriod(from: string, to: string | null) {
  if (!from || (to && to <= from))
    throw Error("Ngày kết thúc phải sau ngày bắt đầu hiệu lực.");
}
export function readRate(text: string) {
  if (!/^\d+$/.test(text) || !Number.isSafeInteger(Number(text)))
    throw Error(
      "Nhập số nguyên VND không âm, không dùng dấu phân cách và không vượt quá giới hạn số nguyên an toàn.",
    );
  return Number(text);
}
export const rateCodes = [
  "BASE_SALARY",
  "MEAL_ALLOWANCE",
  "TRANSPORT_ALLOWANCE",
  "PHONE_ALLOWANCE",
  "POSITION_ALLOWANCE",
];
export function unit(code: string) {
  return ["MEAL_ALLOWANCE", "TRANSPORT_ALLOWANCE"].includes(code)
    ? "ngày đủ điều kiện"
    : "tháng";
}
type Interval = { effectiveFrom: string; effectiveTo: string | null };
export function contains(source: Interval, target: Interval) {
  return (
    source.effectiveFrom <= target.effectiveFrom &&
    (!source.effectiveTo ||
      (!!target.effectiveTo && target.effectiveTo <= source.effectiveTo))
  );
}
export function latest(
  rows: { planCode: string; versionNo: number }[],
  code: string,
) {
  return rows.reduce(
    (max, r) => (r.planCode === code ? Math.max(max, r.versionNo) : max),
    0,
  );
}
