import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { DateTimeField } from "../../components/DateTimeField";
import { post } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { field } from "../attendance/field";
import { Form } from "./Form";
import type { Order, Context, Line } from "./model";
const labels: Record<string, string> = {
  UNCONFIRM: "Hủy xác nhận",
  CALCULATE: "Tính thực tế",
  CONFIRM: "Xác nhận giờ",
  CONFIRM_NO_OVERTIME: "Không phát sinh OT",
};
import { nested } from "./nested";
export function Actual({ ctx, r, d }: { ctx: Context; r: Order; d: Line }) {
  const { account, can } = useAuth();
  const [op, set] = useState("");
  const url = ctx.url + "/" + r.id + "/details/" + d.id;
  const independent =
    account?.employeeId !== ctx.employee &&
    account?.accountId !== r.requesterId;
  const confirm =
    independent &&
    can("overtime.confirm", nonSelfScopes) &&
    d.calculationId &&
    !d.stale;
  const choices: string[] = [];
  if (
    ctx.management &&
    independent &&
    d.confirmationId &&
    d.calculationId &&
    can("overtime.unconfirm", nonSelfScopes)
  )
    choices.push("UNCONFIRM");
  if (
    ctx.management &&
    r.status === "APPROVED" &&
    !d.confirmationId &&
    account?.employeeId !== ctx.employee
  ) {
    if (can("overtime.calculate", nonSelfScopes)) choices.push("CALCULATE");
    if (confirm) choices.push("CONFIRM", "CONFIRM_NO_OVERTIME");
  }
  return (
    <>
      <div className="ws-tools">
        {d.stale && <p>Nguồn chấm công đã thay đổi, cần tính lại.</p>}
        {d.resignationConflict && <p>Xung đột ngày nghỉ việc.</p>}
        {d.calculationException && <p>Ngoại lệ · {d.calculationException}</p>}
        {d.confirmationStatus === "OVERDUE_CONFIRMATION" && (
          <p>Quá hạn xác nhận</p>
        )}
        {choices.map((k) => (
          <button
            className="button button-secondary"
            key={k}
            onClick={() => set(k)}
          >
            {labels[k]}
          </button>
        ))}
      </div>
      {op && (
        <Form
          ctx={nested(ctx, () => set(""))}
          title={labels[op]}
          save={async (f, requestKey) => {
            if (op === "CALCULATE") {
              const x = await post<{
                calculationId: number;
                exceptionCode: string | null;
              }>(url + "/calculate", {});
              return (
                "Đã tính #" +
                x.calculationId +
                (x.exceptionCode
                  ? " · Ngoại lệ " + x.exceptionCode
                  : " · Cần xác nhận riêng.")
              );
            }
            const reason = field(f, "reason"),
              a = field(f, "start"),
              b = field(f, "end"),
              asset = field(f, "asset");
            if (!reason) throw Error("Nhập lý do.");
            if ((a || b) && (!a || !b || a >= b || !asset))
              throw Error(
                "Giờ điều chỉnh cần đủ hai mốc tăng dần và ID minh chứng.",
              );
            if (
              a &&
              d.timezone !== "Asia/Ho_Chi_Minh" &&
              d.timezone !== "Asia/Bangkok"
            )
              throw Error("Kiểm tra lại múi giờ nghiệp vụ.");
            const instant = (t: string) =>
              t
                ? new Date(d.workDate + "T" + t + ":00+07:00").toISOString()
                : undefined;
            const result = await post<{
              version: number;
              limitIssueId: number | null;
            }>(url + "/confirmations", {
              requestKey,
              reason,
              operation: op,
              expectedVersion: d.lastVersion,
              calculationId: d.calculationId,
              start: instant(a),
              end: instant(b),
              evidenceAssetId: asset ? Number(asset) : undefined,
            });
            return (
              labels[op] +
              " · Phiên " +
              result.version +
              (result.limitIssueId
                ? " · Vượt hạn mức #" + result.limitIssueId
                : "")
            );
          }}
        >
          <p>
            Đơn #{r.id} · {date(d.workDate)} · {d.requestedStart.slice(0, 5)} –{" "}
            {d.requestedEnd.slice(0, 5)}
          </p>
          {op === "CALCULATE" ? (
            <p>
              Tính theo nguồn chấm công hiện hành. Thao tác này lưu kết quả
              tính, chưa xác nhận quyền lợi.
            </p>
          ) : (
            <>
              {op === "CONFIRM" && (
                <>
                  <p>
                    Để trống hai giờ để dùng kết quả tính #{d.calculationId}.
                    Chỉ nhập khi điều chỉnh có minh chứng.
                  </p>
                  <label>
                    Bắt đầu thực tế
                    <DateTimeField kind="time" name="start" />
                  </label>
                  <label>
                    Kết thúc thực tế
                    <DateTimeField kind="time" name="end" />
                  </label>
                </>
              )}
              <label>
                ID minh chứng đã lưu
                <input
                  type="number"
                  min="1"
                  max={Number.MAX_SAFE_INTEGER}
                  name="asset"
                  disabled={op === "UNCONFIRM"}
                />
              </label>
              <label>
                Lý do
                <textarea name="reason" required maxLength={2000} />
              </label>
            </>
          )}
        </Form>
      )}
    </>
  );
}
