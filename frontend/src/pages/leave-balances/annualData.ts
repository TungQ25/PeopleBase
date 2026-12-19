import type { AssignmentEmployee } from "./assignmentData";
import type { Entry } from "./units";

export type AnnualSelection = { id: number; start: string };
export type AnnualBalance = {
  entitlementId: number;
  yearStart: string;
  nextYearStart: string;
  entitled: number;
  carryForward: number;
  adjustment: number;
  pending: number;
  priorYearPendingReserve: number;
  used: number;
  available: number;
  closed: boolean;
  issues: { operation: string; basisDate: string; code: string }[];
};
export type AnnualEntry = Omit<Entry, "sourceEntry"> & {
  businessDate: string;
  recordedAt: string;
  availableBefore: number;
  availableAfter: number;
  actorId: number;
  reason: string;
};
export type AnnualOpening = { actorId: number; recordedAt: string; reason: string | null };
export type AnnualWorkspace = {
  employee: AssignmentEmployee;
  businessDate: string;
  timezone: string;
  yearStart: string;
  nextYearStart: string;
  policy: { code: string; name: string; revisionNo: number; basisDate: string } | null;
  initializationBlocker: string | null;
  canAdjust: boolean;
  balance: AnnualBalance | null;
  entries: AnnualEntry[];
  opening: AnnualOpening | null;
};
export type AnnualRoster = {
  items: { employee: AssignmentEmployee; balance: AnnualBalance }[];
  total: number;
  page: number;
  size: number;
  businessDate: string;
};
export type AnnualDecision = { outcome: string; available: number; entryNo: number | null };

export const annualIssueLabels: Record<string, string> = {
  POSTED: "Đã ghi giao dịch",
  BELOW_THRESHOLD: "Chưa đạt ngưỡng tích lũy",
  ISSUE_POLICY: "Thiếu chính sách hợp lệ",
  ISSUE_EMPLOYMENT: "Cần xác minh quan hệ lao động",
  ISSUE_EVIDENCE: "Chưa đủ minh chứng",
};

export const annualUrl = ({ id, start }: AnnualSelection) => "/api/leave/employees/" + id + "/annual-balances/" + start;
const number = new Intl.NumberFormat("vi-VN", { maximumFractionDigits: 2 });
export const days = (amount: number) => number.format(amount) + " ngày";
export const signedDays = (amount: number) => (amount > 0 ? "+" : "") + days(amount);

export function readAdjustment(value: string) {
  const text = value.trim().replace(",", ".").replace("−", "-");
  if (!/^[+-]?(?:\d{1,8}(?:\.(?:0|5)0?)?|\.[05]0?)$/.test(text)) return null;
  const amount = Number(text);
  return amount ? amount : null;
}
