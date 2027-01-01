import type { EffectiveGrant } from "../../types";
export const url = "/api/payroll-finance";
export const labels: Record<string, string> = {
  PENDING: "Đang chờ", SUCCESS: "Thành công", FAILED: "Thất bại", REVERSED: "Đã đảo",
  DRAFT: "Nháp", PENDING_APPROVAL: "Chờ duyệt", APPROVED: "Đã duyệt", REJECTED: "Đã từ chối", POSTED: "Đã ghi nhận",
  PROPOSED: "Đề xuất", DECIDED: "Đã quyết định", SUPERSEDED: "Đã có bản mới", PREPARED: "Đã chuẩn bị",
  DELIVERED: "Đã cung cấp", EXPIRED: "Hết hạn", REVOKED: "Đã thu hồi", BANK_TRANSFER: "Chuyển khoản", CASH: "Tiền mặt",
  OUTSTANDING: "Còn phải trả", OVERDUE: "Quá hạn", SETTLED: "Đã thanh toán đủ", ZERO_BALANCE_SETTLED: "Không phát sinh phải trả",
  OTHER_EARNINGS: "Thu nhập khác", OTHER_DEDUCTIONS: "Khấu trừ khác", PROJECT_BONUS: "Thưởng dự án", ADVANCE_RECOVERY: "Thu hồi tạm ứng",
  BASE_SALARY: "Lương cơ bản", OVERTIME_PAY: "Lương làm thêm giờ", KPI_BONUS: "Thưởng KPI", AUTHENTICATED_PORTAL: "Cổng đã xác thực", VERIFIED_SECURE_CHANNEL: "Kênh bảo mật đã xác minh",
};
export function label(value: unknown) { return labels[String(value)] ?? String(value ?? "—"); }
export function money(value: unknown) {
  return typeof value === "string" && /^-?\d+$/.test(value) ? `${BigInt(value).toLocaleString("vi-VN")} ₫` : "—";
}
export function id(value: unknown) { return typeof value === "string" && /^[1-9]\d*$/.test(value) ? value : undefined; }
export function day(value: unknown) { return typeof value === "string" && /^\d{4}-\d{2}-\d{2}$/.test(value) ? new Date(value + "T00:00:00Z").toLocaleDateString("vi-VN", { timeZone: "UTC" }) : "—"; }
export function instant(value: unknown) { return typeof value === "string" && Number.isFinite(Date.parse(value)) ? new Date(value).toLocaleString("vi-VN", { timeZone: "UTC" }) + " UTC" : "—"; }
export function roleGrant(grants: readonly EffectiveGrant[] | undefined, permission: string) {
  return grants?.some(g => g.permission === permission && ["TEAM", "DEPARTMENT", "ORGANIZATION"].includes(g.scope)
    && !!g.source && !["EMPLOYEE", "TEAM_MANAGER", "DEPARTMENT_MANAGER", "CEO"].includes(g.source)) ?? false;
}
export type Row = Record<string, string | number | boolean | null>;
export interface Slip {
  id: string; employee_id: string; employee_name: string; employee_code: string; period_id: string; period_code: string;
  net_amount: string; original_due_date: string; version: string; outstanding: Row | null;
}
export interface Detail extends Omit<Slip, "outstanding"> {
  outstanding: Row | null; instructions: Row[]; payments: Row[]; ledger: Row[];
  exceptions: (Row & { allowedDecisions: string[] })[]; decisions: Row[]; allowedActions: string[];
  dependencies: Record<string, boolean>; businessDate: string; timezone: string;
}
export interface Candidate { assetId: string; label: string; version: string }
export interface Result { recordIds: string[]; auditId: string; version: string; state: string }
