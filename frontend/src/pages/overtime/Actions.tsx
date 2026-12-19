import { useState } from "react";
import { Command } from "../attendance/Command";
import { post } from "../my-attendance/data";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { states, type Context, type Order } from "./model";
import { nested } from "./nested";
export function Actions({ ctx, r }: { ctx: Context; r: Order }) {
  const { can, account } = useAuth();
  const self = account?.employeeId === ctx.employee,
    creator = account?.accountId === r.requesterId;
  const [action, set] = useState("");
  const pending = r.status === "PENDING_APPROVAL";
  const review =
    pending &&
    ctx.management &&
    !self &&
    !creator &&
    can("overtime.approve", nonSelfScopes);
  const labels: Record<string, string> = {
    APPROVE: "Duyệt đơn",
    REJECT: "Từ chối đơn",
    WITHDRAW: "Rút về nháp",
    CANCEL: "Hủy đơn",
  };
  const allowed = {
    APPROVE: review,
    REJECT: review,
    WITHDRAW:
      pending &&
      (self
        ? can("overtime.create", ["SELF"])
        : creator && can("overtime.create_for_others", nonSelfScopes)),
    CANCEL:
      ctx.management && (pending || ["DRAFT", "APPROVED"].includes(r.status)) &&
      !r.details.some((d) => d.confirmationId) &&
      can("overtime.cancel", self ? ["SELF"] : nonSelfScopes),
  };
  const url = ctx.url + "/" + r.id;
  if (!Object.values(allowed).some(Boolean)) return null;
  return (
    <div className="ws-tools">
      {Object.entries(allowed).map(
        ([k, ok]) =>
          ok && (
            <button
              key={k}
              className={
                "button button-" + (k === "APPROVE" ? "primary" : "secondary")
              }
              onClick={() => set(k)}
            >
              {labels[k]}
            </button>
          ),
      )}
      {action && (
        <Command
          title={labels[action] + " #" + r.id}
          close={() => set("")}
          done={nested(ctx, () => set("")).done}
          submit={async (_, requestKey, reason) => {
            const result = await post<{
              status: string;
              issueId: number | null;
            }>(url + "/actions", {
              requestKey,
              expectedVersion: r.version,
              reason,
              operation: action,
            });
            return (
              "Đơn #" +
              r.id +
              " · " +
              states[result.status] +
              (result.issueId ? " · Ngoại lệ #" + result.issueId : "")
            );
          }}
        >
          <p>
            Nhân viên #{ctx.employee} · {r.reason}
          </p>
          {action === "APPROVE" && (
            <p>
              Duyệt toàn bộ khoảng giờ đề nghị. Giờ thực tế cần được xác nhận
              riêng.
            </p>
          )}
        </Command>
      )}
    </div>
  );
}
