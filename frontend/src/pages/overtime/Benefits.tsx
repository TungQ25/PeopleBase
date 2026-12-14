import { useState } from "react";
import { Credit } from "./Credit";
import { Command } from "../attendance/Command";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { post, useData } from "../my-attendance/data";
import { seconds } from "../leave-balances/units";
import { types, type Context, type Order } from "./model";
type Benefit = {
  detailId: number;
  confirmationId: number;
  version: number;
  type: string;
  confirmedSeconds: number;
  paidMultiplier: number | null;
  creditSeconds: number | null;
  creditDeltaSeconds: number | null;
  postingId: number | null;
  reversalId: number | null;
  blocked: boolean;
};
import { nested } from "./nested";
export function Benefits({ r, ctx }: { r: Order; ctx: Context }) {
  const { account, can } = useAuth();
  const [action, set] = useState<{
    operation: string;
    title: string;
    confirmationIds: number[];
  }>();
  const url = ctx.url + "/" + r.id + "/compensation";
  const { state, data } = useData<{ benefits: Benefit[] }>(url);
  const independent =
    ctx.management &&
    account?.employeeId !== ctx.employee &&
    account?.accountId !== r.requesterId;
  const rows = data?.benefits ?? [];
  const target = rows[0]?.type === "PAID" ? "COMPENSATORY_LEAVE" : "PAID";
  return (
    <div className="ot-line">
      <strong>Quyền lợi theo xác nhận</strong>
      {state}
      {rows.map((b) => (
        <div className="ot-line" key={b.confirmationId}>
          <strong>
            #{b.confirmationId} · Phiên {b.version} · {types[b.type]} ·{" "}
            {seconds(b.confirmedSeconds)}
          </strong>
          {b.type === "COMPENSATORY_LEAVE" && (
            <span>
              Quy đổi {b.creditSeconds == null ? "—" : seconds(b.creditSeconds)}
            </span>
          )}
          {b.creditDeltaSeconds != null && (
            <span>Chênh lệch quỹ {seconds(b.creditDeltaSeconds)}</span>
          )}
          {(b.type === "COMPENSATORY_LEAVE" || !!b.creditDeltaSeconds) && (
            <Credit ctx={ctx} id={b.confirmationId} blocked={b.blocked} />
          )}
          {b.blocked && <p>Cần xử lý ngoại lệ trước khi ghi nhận.</p>}
          {b.type === "PAID" && (
            <>
              <span>
                Hệ số {b.paidMultiplier ?? "—"} ·{" "}
                {b.reversalId
                  ? "Đã đảo #" + b.reversalId
                  : b.postingId
                    ? "Đã ghi nguồn #" + b.postingId
                    : "Chưa ghi nguồn lương"}
              </span>
              {independent &&
                can("overtime.post_paid", nonSelfScopes) &&
                b.confirmedSeconds > 0 &&
                !b.reversalId &&
                (!b.blocked || b.postingId != null) && (
                  <button
                    className="text-button"
                    onClick={() =>
                      set({
                        operation: b.postingId ? "REVERSE_PAID" : "POST_PAID",
                        title:
                          (b.postingId
                            ? "Đảo nguồn lương"
                            : "Ghi nguồn lương") +
                          " · #" +
                          b.confirmationId,
                        confirmationIds: [b.confirmationId],
                      })
                    }
                  >
                    {b.postingId ? "Đảo nguồn lương" : "Ghi nguồn lương"}
                  </button>
                )}
            </>
          )}
        </div>
      ))}
      {independent &&
        r.status === "APPROVED" &&
        can("overtime.correct_compensation", nonSelfScopes) &&
        rows.length === r.details.length &&
        rows.length > 0 &&
        rows.every(
          (b) =>
            !b.blocked && b.type !== target && (!b.postingId || b.reversalId),
        ) && (
          <button
            className="button button-secondary"
            onClick={() =>
              set({
                operation: "CORRECT_TYPE",
                title: "Đổi cả đơn sang " + types[target],
                confirmationIds: rows.map((b) => b.confirmationId),
              })
            }
          >
            Đổi cả đơn sang {types[target]}
          </button>
        )}
      {action && (
        <Command
          title={action.title}
          done={nested(ctx, () => set(undefined)).done}
          close={() => set(undefined)}
          submit={async (_, requestKey, reason) => {
            await post(url, {
              operation: action.operation,
              confirmationIds: action.confirmationIds,
              requestKey,
              reason,
              targetType:
                action.operation === "CORRECT_TYPE" ? target : undefined,
            });
            return (
              "Đã xử lý · " +
              action.title +
              ". Kiểm tra lại quyền lợi và đối soát quỹ."
            );
          }}
        >
          <p>
            Đơn #{r.id} · Nhân viên #{ctx.employee} · Xác nhận{" "}
            {action.confirmationIds.join(", ")}
          </p>
          <p>
            Ghi nguồn cho bảng lương chưa phải chi trả. Quỹ nghỉ bù được đối
            soát riêng.
          </p>
        </Command>
      )}
    </div>
  );
}
