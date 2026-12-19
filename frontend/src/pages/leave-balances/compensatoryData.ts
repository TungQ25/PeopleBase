import type { AssignmentEmployee } from "./assignmentData";
import { seconds, type Entry } from "./units";

type Balance = {
  availableSeconds: number;
  pendingSeconds: number;
  usedSeconds: number;
};

type PolicyReference = { id: number; code: string; revisionNo: number };
export type Policies = {
  businessDate: string;
  items: {
    reference: PolicyReference;
    dayContext: string;
    effectiveFrom: string;
    effectiveTo: string | null;
    rate: number;
  }[];
};

export type CompRoster = {
  items: { employee: AssignmentEmployee; balance: Balance }[];
  total: number;
  page: number;
  size: number;
};

export type Movement = {
  entry: Entry & { businessDate: string; recordedAt: string; availableAfter: number; reason: string };
  availableBefore: number;
  actorId: number;
  confirmationId: number | null;
  leaveRequestId: number | null;
  policy: PolicyReference | null;
};

export type Workspace = {
  employee: AssignmentEmployee;
  timezone: string;
  balance: Balance | null;
  history: Movement[];
};

export type OtSource = {
  confirmationId: number;
  versionNo: number;
  workDate: string;
  confirmedAt: string;
  policy: PolicyReference | null;
  rate: number | null;
  confirmedSeconds: number | null;
  expectedSeconds: string;
  netSeconds: string;
  deltaSeconds: string;
  canCredit: boolean;
  canReconcile: boolean;
};

export const compUrl = (id: number) => "/api/leave/employees/" + id + "/compensatory-balance";
export const compPolicyLabel = (ref: PolicyReference | null) => ref ? ref.code + " · Phiên " + ref.revisionNo : "—";
export const number = new Intl.NumberFormat("vi-VN", { maximumFractionDigits: 12 });
export const compDuration = (value: number) => seconds(value).replace(/^([−]?)0 phút (?=\d)/,"$1").replace(".",",");
const hourNumber = new Intl.NumberFormat("vi-VN", { maximumFractionDigits: 3 });
export function compHours(value: number) {
  const hours = value / 3600;
  const text = hourNumber.format(hours) + " giờ";
  if (value > 0 && hours < 0.001) return "< 0,001 giờ";
  return Math.round(hours * 1000) / 1000 === hours ? text : "≈ " + text;
}
