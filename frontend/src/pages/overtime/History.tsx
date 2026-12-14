import { useState } from "react";
import { Command } from "../attendance/Command";
import { Alert } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { timestamp } from "../../utils/localDateTime";
import { post, useData } from "../my-attendance/data";
import type { Context, Order } from "./model";
type Event = { operation: string; actorId: number; at: string; reason: string };
type History = {
  events: Event[];
  calculations: { id: number; at: string; exceptionCode: string | null }[];
  confirmations: {
    version: number;
    detailId: number;
    at: string;
    reason: string;
    reopenReason: string | null;
  }[];
  postings: { id: number; kind: string; at: string; reason: string }[];
};
import { nested } from "./nested";
export function History({ ctx, r }: { ctx: Context; r: Order }) {
  const [issue, select] = useState<number>(),
    [open, toggle] = useState(false);
  const { account, can } = useAuth();
  const path = ctx.url + "/" + r.id;
  const { state, data } = useData<History>(open ? path + "/history" : null);
  const confirmationId = r.details.find(
    (d) =>
      d.id ===
      r.issues.find((i) => i.id === issue && i.code === "POLICY_LIMIT")
        ?.detailId,
  )?.confirmationId;
  return (
    <>
      {r.issues.map((i) => (
        <Alert
          key={i.source + i.id}
          type={i.resolvedAt ? "success" : "warning"}
        >
          #{i.id} · {i.code} · {i.reason} ·{" "}
          {i.resolvedAt
            ? "Đã xử lý"
            : i.blocking
              ? "Đang chặn"
              : "Cần kiểm tra"}
          {!i.resolvedAt &&
            i.code === "POLICY_LIMIT" &&
            ctx.management &&
            account?.employeeId !== ctx.employee &&
            r.requesterId !== account?.accountId &&
            can("overtime.resolve_exception", nonSelfScopes) &&
            r.details.some((d) => d.id === i.detailId && d.confirmationId) && (
              <button className="text-button" onClick={() => select(i.id)}>
                Ghi nhận vượt hạn mức
              </button>
            )}
        </Alert>
      ))}
      {issue && confirmationId && (
        <Command
          title={"Ghi nhận ngoại lệ #" + issue}
          done={nested(ctx, () => select(undefined)).done}
          close={() => select(undefined)}
          submit={async (_, requestKey, reason) => {
            await post(path + "/compensation", {
              requestKey,
              reason,
              operation: "ACKNOWLEDGE_LIMIT",
              issueId: issue,
              confirmationIds: [confirmationId],
            });
            return "Đã ghi nhận ngoại lệ #" + issue;
          }}
        >
          <p>Giữ nguyên hạn mức và thời gian đã xác nhận.</p>
        </Command>
      )}
      <button className="text-button" onClick={() => toggle(!open)}>
        {open ? "Ẩn lịch sử" : "Lịch sử xử lý"}
      </button>
      {open && (
        <>
          {state}
          {data && (
            <div className="ot-line">
              {data.events.map((e, i) => (
                <span key={i}>
                  {timestamp(e.at)} · {e.operation} · Tài khoản #{e.actorId} ·{" "}
                  {e.reason}
                </span>
              ))}
              {data.calculations.map((c) => (
                <span key={c.id}>
                  {timestamp(c.at)} · Lần tính #{c.id} {c.exceptionCode}
                </span>
              ))}
              {data.confirmations.map((c) => (
                <span key={c.detailId + "-" + c.version}>
                  {timestamp(c.at)} · Chi tiết #{c.detailId} · Phiên {c.version}{" "}
                  · {c.reason}{" "}
                  {c.reopenReason && " · Đã mở lại: " + c.reopenReason}
                </span>
              ))}
              {data.postings.map((p) => (
                <span key={p.id}>
                  {timestamp(p.at)} · {p.kind} #{p.id} · {p.reason}
                </span>
              ))}
            </div>
          )}
        </>
      )}
    </>
  );
}
