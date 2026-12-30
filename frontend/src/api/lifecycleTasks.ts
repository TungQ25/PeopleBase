import { request } from "./client";

export type TaskState = "TODO" | "IN_PROGRESS" | "DONE" | "VERIFIED" | "WAIVED" | "CANCELLED";
export type CaseKind = "ONBOARDING" | "OFFBOARDING";
export type TaskAction = "start" | "progress" | "complete" | "verify" | "waive" | "cancel" | "assign" | "edit";
export type LifecycleTask = {
  id: string; caseId: string | null; employeeId: string | null; employeeCode: string | null; employeeName: string | null;
  kind: CaseKind; resignationId: string | null; title: string; description: string | null; assigneeId: string | null; assigneeName: string | null;
  dueDate: string | null; mandatory: boolean; status: TaskState; version: number; caseVersion: number | null;
  result: string | null; completedAt: string | null; verifiedAt: string | null; waivedAt: string | null;
  cancelledAt: string | null; overdue: boolean; selfProjection: boolean; actions: TaskAction[];
};
export type LifecycleCase = {
  id: string; employeeId: string; employeeCode: string; employeeName: string; kind: CaseKind;
  resignationId: string | null; resourceDate: string; status: "OPEN" | "COMPLETED"; version: number;
  actions: ("create-task" | "complete-case")[]; tasks: LifecycleTask[];
};
export type TaskEvent = { id: string; action: string; occurredAt: string; actorId: string | null;
  reason: string | null; result: string | null; taskVersion: number | null; caseVersion: number | null;
  previousStatus: TaskState | null; status: TaskState; previousAssigneeId: string | null; assigneeId: string | null };
export type TaskDetail = { task: LifecycleTask; history: TaskEvent[] };
export type TaskPage = { items: LifecycleTask[]; total: number; pending: number; overdue: number; completed: number;
  page: number; size: number; businessDate: string };
export type CaseOptions = { canCreate: boolean; items: LifecycleCase[] };
export type TaskAssignee = { accountId: string; employeeId: string; name: string; code: string };
export type TaskReceipt = { id: string; caseId: string | null; version: number; caseVersion: number | null; status: string };
export const lifecycleTasks = {
  createCase: (employeeId: string, kind: CaseKind, resignationId: string | undefined, reason: string) =>
    request<TaskReceipt>("/api/lifecycle-cases", { method: "POST", body: JSON.stringify({ employeeId, kind, resignationId, reason }) }),
  command: (task: LifecycleTask, action: Exclude<TaskAction, "edit">, reason: string, result?: string, assigneeId?: string) =>
    request<TaskReceipt>(`/api/lifecycle-tasks/${task.id}/${action}`, { method: "POST",
      body: JSON.stringify({ version: task.version, confirmed: true, reason, result, assigneeId }) }),
  completeCase: (record: LifecycleCase, reason: string) => request<TaskReceipt>(`/api/lifecycle-cases/${record.id}/complete`, {
    method: "POST", body: JSON.stringify({ version: record.version, confirmed: true, reason }),
  }),
  save: (record: LifecycleCase, task: LifecycleTask | undefined, body: {
    title: string; description: string; assigneeId: string; dueDate: string | null; mandatory: boolean; reason: string;
  }) => request<TaskReceipt>(`/api/lifecycle-cases/${record.id}/tasks${task ? "/" + task.id : ""}`, {
    method: task ? "PUT" : "POST", body: JSON.stringify({ ...body, version: task?.version ?? record.version }),
  }),
};
