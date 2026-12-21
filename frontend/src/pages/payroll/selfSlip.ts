import type { Version } from "./Slip";

export type PublishedDocument = { revision: number; publishedAt: string };

const settlementLabels: Record<string, string> = {
  OUTSTANDING: "Còn phải trả",
  OVERDUE: "Quá hạn",
  SETTLED: "Đã tất toán",
  ZERO_BALANCE_SETTLED: "Đã tất toán số dư 0",
};

export const selfSettlementLabel = (status: string | null) =>
  (status && settlementLabels[status]) || "Chưa có dữ liệu";

export function publishedDetail(v: Version, document: PublishedDocument | null | undefined, employee: number, id: number) {
  return visible(v, employee, id) && document != null && Number.isSafeInteger(document.revision)
    && document.revision > 0 && Number.isFinite(Date.parse(document.publishedAt));
}

export function visible(v: Version, employee: number, id: number) {
  return (
    v.employeeId === employee &&
    v.payslipId === id &&
    v.complete &&
    v.selected &&
    v.runStatus === "APPROVED"
  );
}
export function readId(value: string) {
  const n = Number(value);
  return /^[1-9]\d*$/.test(value) && Number.isSafeInteger(n) ? n : null;
}
