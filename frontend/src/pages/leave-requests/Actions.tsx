import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { post } from "../my-attendance/data";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { path, types, statuses, type Details, type Context } from "./data";

export type Choice = {
  operation: string;
  workflowId: number;
  version: number;
  title: string;
};
export function Buttons({
  ctx,
  data,
  pick,
}: {
  ctx: Context;
  data: Details;
  pick: (choice: Choice) => void;
}) {
  const { account, can } = useAuth();
  const r = data.request;
  const actions: Choice[] = [];
  const other = account?.employeeId !== ctx.employee;
  const grant = (name: string) => can("leave." + name, nonSelfScopes);
  const requester =
    (!other && !ctx.management) ||
    (other && data.createdByMe && grant("create_for_others"));
  if (requester && (r.status === "DRAFT" || r.status.startsWith("PENDING")))
    actions.push({
      operation: "WITHDRAW",
      title: "Rút đơn",
      workflowId: r.id,
      version: r.version,
    });
  if (
    requester &&
    r.status === "APPROVED" &&
    can("leave.cancel_request") &&
    !data.steps.length
  )
    actions.push({
      operation: "REQUEST_CANCEL",
      title: "Đề nghị hủy",
      workflowId: r.id,
      version: r.version,
    });
  for (const s of data.steps) {
    if (s.code === "CANCELLATION") {
      const cancel = data.cancellations.find((c) => c.id === s.workflowId);
      if (
        cancel &&
        ctx.management &&
        other &&
        !s.mine &&
        grant("cancel_approve") &&
        (!s.assigned || s.assigned === account?.accountId)
      ) {
        const target = { workflowId: cancel.id, version: cancel.version };
        if (!s.blocked)
          actions.push({ ...target, operation: "APPROVE", title: "Duyệt hủy" });
        if (grant("reject"))
          actions.push({
            ...target,
            operation: "REJECT",
            title: "Từ chối hủy",
          });
      }
      continue;
    }
    if (!ctx.management || !other || s.mine) continue;
    const add = (operation: string, title: string) =>
      actions.push({
        operation,
        title,
        workflowId: s.workflowId,
        version: r.version,
      });
    if (grant("reroute") && s.assigned !== account?.accountId)
      add("REROUTE", "Đổi người duyệt");
    const qualified =
      s.code === "HR"
        ? grant("approve_hr")
        : s.code === "MANAGER"
          ? grant("approve_manager")
          : s.code === "CEO_MANAGER_HR" &&
            grant("approve_hr") &&
            grant("approve_manager");
    if (qualified && s.assigned === account?.accountId) {
      if (!s.blocked) add("APPROVE", "Duyệt đơn");
      if (grant("reject")) add("REJECT", "Từ chối đơn");
    }
  }
  return (
    <div className="ws-tools">
      {actions.map((a) => (
        <button
          key={a.operation}
          className={
            "button " +
            (a.operation === "APPROVE" ? "button-primary" : "button-secondary")
          }
          onClick={() => pick(a)}
        >
          {a.title}
        </button>
      ))}
    </div>
  );
}
export function Action({
  ctx,
  data,
  choice,
  close,
}: {
  ctx: Context;
  data: Details;
  choice: Choice;
  close: () => void;
}) {
  const { operation, workflowId, version: expectedVersion, title } = choice;
  return (
    <Command
      title={title + " #" + workflowId}
      close={close}
      done={ctx.done}
      submit={async (f, requestKey, reason) => {
        const alternateAccountId =
          operation === "REROUTE" ? Number(field(f, "alternate")) : undefined;
        const v = await post<{ status: string; workflowId: number }>(
          path(ctx.employee) + "/" + workflowId + "/actions",
          {
            operation,
            expectedVersion,
            requestKey,
            reason,
            alternateAccountId,
          },
        );
        return (
          title +
          " · #" +
          v.workflowId +
          " · " +
          (statuses[v.status] ?? v.status)
        );
      }}
    >
      <p>
        Nhân viên #{ctx.employee} · {types[data.request.leaveType]} ·{" "}
        {data.request.requestedDays} ngày
      </p>
      {operation === "REQUEST_CANCEL" && (
        <p>Đơn đã duyệt còn hiệu lực cho tới khi yêu cầu hủy được duyệt.</p>
      )}
      {operation === "REROUTE" && (
        <>
          <p>
            Chỉ thay người duyệt khi chưa phân công hoặc người hiện tại không
            còn đủ điều kiện.
          </p>
          <label>
            ID tài khoản thay thế
            <input
              type="number"
              name="alternate"
              min="1"
              max={Number.MAX_SAFE_INTEGER}
              required
            />
          </label>
        </>
      )}
    </Command>
  );
}
