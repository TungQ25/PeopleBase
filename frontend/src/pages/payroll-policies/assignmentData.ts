import { root, unit } from "./model.ts";
import type { Period } from "./period";

export const compensationUrl = root + "compensation/";

export type Assignment = Period & {
  id: number; employeeId: number; componentCode: string; contractId: number | null; decisionAssetId: number;
  decidedById: number; decidedAt: string;
};
export type EmployeeLabel = { id: number; code: string | null; name: string | null };
export type AssignmentRow = { assignment: Assignment; rateText: string; employee: EmployeeLabel };
export type AssignmentWorkspace = {
  businessDate: string; active: number; future: number; items: AssignmentRow[]; nextBeforeId: number | null;
};
type ChangeEvent = {
  action: string; actorId: number | null; occurredAt: string; reason: string;
  effectiveTo: string | null; decisionAssetId: number | null; successorId: number | null;
};
export type AssignmentDetail = {
  row: AssignmentRow; events: ChangeEvent[]; predecessorId: number | null; canChange: boolean; lockedThrough: string | null;
};

export function employeeName(employee: EmployeeLabel) {
  return [employee.name,employee.code].filter(Boolean).join(" · ") || "Nhân viên #" + employee.id;
}

export function assignmentStatus(row: Period,on: string) {
  if (row.effectiveFrom > on) return "Sắp hiệu lực";
  return row.effectiveTo && row.effectiveTo <= on ? "Hết hiệu lực" : "Đang hiệu lực";
}

export function readAssignmentRate(value: string) {
  if (!/^\d{1,18}$/.test(value)) throw Error("Nhập số nguyên VND không âm, tối đa 18 chữ số.");
  return BigInt(value).toString();
}

export function assignmentRate(value: string,component: string) {
  return BigInt(value).toLocaleString("vi-VN") + " ₫ / " + unit(component);
}
