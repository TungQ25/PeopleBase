import type { AnnualBalance } from "../leave-balances/annualData";
import { date, nextDate } from "../my-attendance/format";

export const types: Record<string, string> = {
  ANNUAL_LEAVE: "Phép năm",
  UNPAID_LEAVE: "Nghỉ không lương",
  COMPENSATORY_LEAVE: "Nghỉ bù",
};
export const statuses: Record<string, string> = {
  DRAFT: "Nháp",
  PENDING: "Chờ duyệt",
  PENDING_HR_APPROVAL: "Chờ nhân sự duyệt",
  PENDING_MANAGER_APPROVAL: "Chờ quản lý duyệt",
  APPROVED: "Đã duyệt",
  CANCELLED: "Đã hủy",
  REJECTED: "Đã từ chối",
  PENDING_CANCELLATION_APPROVAL: "Chờ duyệt hủy",
};
export const units: Record<string, string> = {
  MORNING_SHIFT: "Ca sáng",
  AFTERNOON_SHIFT: "Ca chiều",
  DAY: "Cả ngày",
};
export const operations: Record<string, string> = {
  CREATE: "Tạo đơn",
  DRAFT: "Lưu nháp",
  EDIT: "Sửa đơn",
  UPDATE: "Cập nhật",
  SUBMIT: "Gửi đơn",
  APPROVE: "Duyệt",
  REJECT: "Từ chối",
  REROUTE: "Đổi người duyệt",
  WITHDRAW: "Rút đơn",
  REQUEST_CANCEL: "Đề nghị hủy",
};
export type Shift = { date: string; unit: string; scheduledShiftId: number };
export type Summary = {
  id: number;
  requestCode: string;
  leaveType: string;
  status: string;
  version: number;
  firstDate: string;
  lastDate: string;
  requestedDays: number;
};
export type Step = {
  workflowId: number;
  code: string;
  assigned: number | null;
  mine: boolean;
  blocked: boolean;
  reason: string;
};
export type Department = { id: number; name: string };
export type EmployeeLabel = { id: number; code: string | null; name: string | null; department: Department | null };
type Cancellation = { id: number; status: string; version: number; requestCode: string; reason: string; submittedAt: string | null };
export type ManagementRow = { employee: EmployeeLabel; request: Summary; units: string[];
  cancellationStatus?: string | null; step?: Step; cancellation?: Cancellation | null };
export type Review = { workflowId: number; approve: boolean; reject: boolean; reroute: boolean; approvalBlocker: string | null;
  originalApprover: number | null; candidates: { id: number; label: string | null }[] };
export const stepLabels: Record<string,string> = {
  MANAGER: "Quản lý",
  HR: "Nhân sự",
  CEO_MANAGER_HR: "Quản lý và nhân sự",
  CANCELLATION: "Duyệt hủy",
};
export const employeeLabel = (employee: EmployeeLabel) =>
  employee.name ? employee.name + (employee.code ? " · " + employee.code : "") : "Nhân viên #" + employee.id;
export type Details = {
  createdByMe: boolean;
  steps: Step[];
  decisions: {
    workflowId: number;
    decision: string;
    decidedAt: string;
    reason: string;
    stepCode: string | null;
    actorId: number | null;
  }[];
  request: Summary;
  reason: string;
  createdAt: string;
  timezone: string;
  pendingDays: number | null;
  pendingSeconds: number | null;
  withdrawal: { reason: string; withdrawnAt: string } | null;
  personalActions: { canWithdraw: boolean; canRequestCancellation: boolean; cancellationBlocked: string | null } | null;
  requestBalances: (LeaveYear & { earned: number; used: number; pending: number; available: number; requestPending: number; closed: boolean })[];
  review: Review[];
  routing: { step: string; previous: number | null; alternate: number; actor: number; reason: string; at: string }[];
  shifts: Shift[];
  effectiveShifts: Shift[];
  events: {
    operation: string;
    workflowId: number;
    version: number;
    recordedAt: string;
    status: string;
  }[];
  cancellations: Cancellation[];
  corrections: {
    revision: number;
    before: Shift;
    after: Shift;
    recordedAt: string;
    reason: string;
  }[];
};
export type Context = {
  management?: boolean;
  employee: number;
  employeeLabel?: string;
  revision: number;
  done: (text: string) => void;
};
export const path = (id: number) => "/api/leave/employees/" + id + "/requests";
export type LeaveYear = Pick<AnnualBalance, "yearStart" | "nextYearStart">;
export type CompensatoryBalance = { availableSeconds: number; pendingSeconds: number; usedSeconds: number };
export const leaveYearLabel = (year: LeaveYear) => date(year.yearStart) + " – " + date(nextDate(year.nextYearStart, -1));
