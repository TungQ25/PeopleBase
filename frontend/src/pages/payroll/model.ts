export const url = "/api/payroll/periods";
export const labels: Record<string, string> = {
  OPEN: "Đang mở",
  INPUT_LOCKED: "Đã khóa đầu vào",
  CALCULATED: "Đã tính",
  IN_REVIEW: "Đang rà soát",
  APPROVED: "Đã duyệt",
  CLOSED: "Đã đóng",
};
export type Period = {
  id: number;
  code: string;
  planCode: string;
  policyId: number;
  policyVersionNo: number;
  startDate: string;
  endDate: string;
  payoutTargetDate: string;
  status: string;
  revision: number;
  displayName: string | null;
};
export type Context = {
  period: Period;
  path: string;
  done: (s: string) => void;
};
export function checkMonth(
  month: string,
  payout: string,
  p: { effectiveFrom: string; effectiveTo: string | null },
) {
  const end = new Date(month + "-01T00:00:00Z");
  end.setUTCMonth(end.getUTCMonth() + 1, 0);
  const last = end.toISOString().slice(0, 10);
  if (payout < last)
    throw Error("Ngày trả dự kiến phải từ ngày cuối tháng trở đi.");
  if (
    p.effectiveFrom > month + "-01" ||
    (p.effectiveTo && p.effectiveTo <= last)
  )
    throw Error("Chính sách lương phải bao phủ toàn bộ tháng.");
}
export function money(v: number | null) {
  return v == null
    ? "Chưa có số liệu"
    : Number.isSafeInteger(v)
      ? v.toLocaleString("vi-VN") + " ₫"
      : "Ngoài giới hạn hiển thị chính xác";
}
