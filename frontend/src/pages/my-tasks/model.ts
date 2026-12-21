export type WorkKind = "ATTENDANCE" | "LEAVE" | "OVERTIME";

export type WorkTask = {
  kind: WorkKind;
  requestId: number;
  reference: string;
  employee: { id: number; name: string | null; code: string | null };
  step: string;
  submittedAt: string | null;
  firstDate: string;
  lastDate: string | null;
  detail: string | null;
  amount: number | null;
};

export type WorkPage = { pendingCount: number; total: number; page: number; size: number; timezone: string; items: WorkTask[] };

export function sourceTarget(params: URLSearchParams) {
  const ids = [params.get("employeeId"), params.get("requestId")];
  if (!ids.every(id => id && /^[1-9]\d*$/.test(id) && Number.isSafeInteger(Number(id)))) return undefined;
  return { employeeId: Number(ids[0]), requestId: Number(ids[1]) };
}

export function taskDestination(task: WorkTask) {
  const params = new URLSearchParams({ employeeId: String(task.employee.id), requestId: String(task.requestId) });
  switch (task.kind) {
    case "ATTENDANCE":
      params.set("tab", "missing");
      return "/attendance?" + params;
    case "LEAVE":
      params.set("assigned", "me");
      params.set("stage", task.step === "HR" ? "hr" : "manager");
      return "/leave-approvals?" + params;
    case "OVERTIME":
      params.set("tab", "approval");
      params.set("month", task.firstDate.slice(0, 7));
      return "/overtime?" + params;
  }
}
