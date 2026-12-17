import type { ManagementLevel } from "../types";
import { request } from "./client";

export type Kind = "TEAM_TRANSFER" | "DEPARTMENT_TRANSFER" | "PROMOTION" | "DEMOTION" | "COMBINED" | "MANAGER_ASSIGNMENT";
export type ChangeStatus = "DRAFT" | "PENDING" | "APPROVED" | "APPLIED" | "CANCELLED" | "REJECTED";
interface Person { employeeId: number; employeeCode: string; fullName: string }
interface Interval { from: string; to: string | null }
interface Assignment extends Interval {
  id: number; departmentId: number | null; department: string | null; teamId: number | null;
  team: string | null; level: ManagementLevel; position: string;
}
interface Change {
  id: number; code: string; status: ChangeStatus; kind: Kind; employee: Person;
  proposedEffectiveDate: string; effectiveDate: string | null; currentStep: number | null; appliedAt: string | null; blocked: boolean;
}
interface Directory {
  items: Change[]; counts: { total: number; pending: number; approved: number; applied: number; draft: number };
  page: number; size: number; businessDate: string; canCreate: boolean;
}
interface Action {
  type: Exclude<Kind, "COMBINED">; departmentId?: number; teamId?: number; level?: ManagementLevel;
}
export interface Draft {
  employeeId: number; fromAssignmentId: number; proposedEffectiveDate: string; reason: string;
  version?: number; actions: Action[];
}
export interface Detail {
  entry: Change; version: number; requesterId: number; createdAt: string; updatedAt: string; reason: string | null;
  source: Assignment; current: Assignment | null; proposed: Omit<Assignment, "id" | "from" | "to">;
  actions: Action[]; canEdit: boolean;
  steps: { number: number; code: string; status: string; decision: string | null; actorId: number | null; decidedAt: string | null; reason: string | null }[];
  issues: { code: string; state: string; blocking: boolean; createdAt: string; resolvedAt: string | null }[];
}
export interface ApplicationStatus {
  approvalEvidenceComplete: boolean;
  canApply: boolean; canRetry: boolean; canRecover: boolean; confirmHrManagerEnd: boolean;
  problem: string | null;
  version: number; businessDate: string; state: "SCHEDULED" | "DUE" | "DATE_PASSED" | "BLOCKED" | "APPLIED";
  receipt: {key:string; businessDate:string; appliedAt:string; actorId:number; assignmentId:number; reason:string} | null;
}
interface History {
  employee: Person; businessDate: string; assignments: Assignment[];
  appointments: (Interval & { department: string; team: string | null })[];
}
export interface Options {
  businessDate: string; candidates: { employee: Person; source: Assignment }[]; more: boolean;
  destinations: { departmentId: number; department: string; teamId: number; team: string }[];
}

export type WorkflowAction = "submit" | "approve" | "reject" | "cancel";
export interface Commands {
  version: number; canSubmit: boolean; canCancel: boolean; canDecide: boolean;
  route: string | null; taskId: number | null; step: number | null; taskVersion: number | null;
  stepCode: string | null; unavailable: string | null; cancellationReason: string | null;
}
export interface InboxItem {
  entry: Change; version: number; taskId: number; taskVersion: number; step: number; stepCode: string;
}
interface Inbox { items: InboxItem[]; total: number; page: number; size: number }

const base = "/api/personnel-changes";
export const personnelApi = {
  execute: (id: number, action: "apply" | "recover", version: number, reason: string, confirmHrManagerEnd?: boolean) =>
    request<{status: ChangeStatus; version: number}>(base + "/" + id + "/" + action, {
      method: "POST", body: JSON.stringify({version, confirmed: true, reason, confirmHrManagerEnd}),
    }),
  applicationStatus: (id: number, version: number) =>
    request<ApplicationStatus>(base + "/" + id + "/application-status?version=" + version),
  inbox: (filters: string) => request<Inbox>(base + "/my-tasks?" + filters),
  commands: (id: number, version: number) => request<Commands>(base + "/" + id + "/workflow?version=" + version),
  command: (id: number, action: WorkflowAction, current: Commands, reason: string) => {
    const { version, step, taskId, taskVersion } = current;
    const body = action === "submit" ? { version } : action === "cancel" ? { version, reason } :
      { version, step, taskId, taskVersion, reason: reason || undefined };
    return request<{status: ChangeStatus; version: number}>(base + "/" + id + "/" + action,
      { method: "POST", body: JSON.stringify(body) });
  },
  directory: (filters: string) => request<Directory>(base + "?" + filters),
  detail: (id: string) => request<Detail>(base + "/" + encodeURIComponent(id)),
  history: (employeeId: string) => request<History>("/api/employees/" + encodeURIComponent(employeeId) + "/assignment-history"),
  options: (search: string, page: number, id?: number) =>
    request<Options>(base + "/options?search=" + encodeURIComponent(search) + "&page=" + page + (id ? "&requestId=" + id : "")),
  save: (payload: Draft, id?: number) => request<Detail>(id ? base + "/" + id : base,
    { method: id ? "PATCH" : "POST", body: JSON.stringify(payload) }),
};
