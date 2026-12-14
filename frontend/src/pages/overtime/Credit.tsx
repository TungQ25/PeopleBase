import { useState } from "react";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { seconds } from "../leave-balances/units";
import { post, useData } from "../my-attendance/data";
import { useAuth } from "../../context/AuthContext";
import { creditAction, type Context } from "./model";
type Source = {
  confirmationId: number;
  expectedSeconds: number;
  netSeconds: number;
  deltaSeconds: number;
};
import { nested } from "./nested";
export function Credit({
  ctx,
  id,
  blocked,
}: {
  ctx: Context;
  id: number;
  blocked: boolean;
}) {
  const [open, set] = useState(false);
  const { can, account } = useAuth();
  const url = "/api/leave/employees/" + ctx.employee + "/compensatory-balance";
  const visible =
    ctx.management &&
    account?.employeeId !== ctx.employee &&
    can("leave.view_compensatory", ["ORGANIZATION"]);
  const { data: s, state } = useData<Source>(
    visible ? url + "/reconciliation-source?confirmationId=" + id : null,
  );
  const action =
    s &&
    creditAction(
      s.deltaSeconds,
      s.netSeconds,
      blocked,
      can("leave.credit_compensatory", ["ORGANIZATION"]),
      can("leave.adjust_compensatory", ["ORGANIZATION"]),
    );
  const title =
    action === "credits" ? "Ghi nhận nghỉ bù" : "Đối soát chênh lệch";
  return (
    <>
      {state}
      {s && (
        <>
          <span>
            Quỹ nghỉ bù · Theo nguồn {seconds(s.expectedSeconds)} · Đã ghi{" "}
            {seconds(s.netSeconds)} · Chênh lệch {seconds(s.deltaSeconds)}
          </span>
          {action && (
            <button className="text-button" onClick={() => set(true)}>
              {title}
            </button>
          )}
          {open && action && (
            <Command
              title={title + " · #" + id}
              close={() => set(false)}
              done={nested(ctx, () => set(false)).done}
              submit={async (f, requestKey, reason) => {
                const result = await post<{
                  creditedSeconds: number;
                  deltaSeconds: number;
                }>(url + "/" + action, {
                  confirmationId: id,
                  reason,
                  requestKey,
                  evidenceAssetId: Number(field(f, "asset")),
                  ...(action === "credits"
                    ? {}
                    : {
                        expectedNetSeconds: s.netSeconds,
                        deltaSeconds: s.deltaSeconds,
                      }),
                });
                return (
                  "Đã ghi vào quỹ nghỉ bù · " +
                  seconds(result.creditedSeconds ?? result.deltaSeconds)
                );
              }}
            >
              <p>
                Nhân viên #{ctx.employee} · Ghi {seconds(s.deltaSeconds)} vào
                quỹ nghỉ bù.
              </p>
              <label>
                ID minh chứng đã lưu
                <input
                  type="number"
                  name="asset"
                  min="1"
                  max={Number.MAX_SAFE_INTEGER}
                  required
                />
              </label>
            </Command>
          )}
        </>
      )}
    </>
  );
}
