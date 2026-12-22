import { useState } from "react";
import { Alert } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import { timestamp } from "../../utils/localDateTime";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { date } from "../my-attendance/format";
import { useData, post } from "../my-attendance/data";
import { seconds, entryAction, type Entry } from "./units";
import type { EmployeeProps } from "./Assignments";
const names: Record<string, string> = {
  ACCRUAL: "Tích lũy",
  ADJUSTMENT: "Điều chỉnh",
  CARRY_FORWARD: "Chuyển phép",
  PRIOR_YEAR_RELEASE: "Hoàn giữ chỗ năm trước",
  RESERVE: "Giữ chỗ",
  RELEASE: "Giải phóng giữ chỗ",
  REVERSAL: "Đảo giao dịch",
  CANCELLATION_REFUND: "Hoàn do hủy đơn",
  CREDIT: "Ghi tăng nghỉ bù",
  RECONCILIATION: "Đối soát",
};
type Row = Entry & {
  businessDate: string;
  recordedAt: string;
  availableAfter: number;
  reason: string;
};
type Props = EmployeeProps & {
  url: string;
  annual?: boolean;
  closed?: boolean;
};
export function Ledger({
  url,
  id,
  revision,
  done,
  annual = false,
  closed = false,
}: Props) {
  const { can, account } = useAuth();
  const { data, state } = useData<Row[]>(url + "/history", revision);
  const [edit, set] = useState<Row | "new">(),
    [page, turn] = useState(0);
  const permission = annual
    ? "leave.adjust_balance"
    : "leave.adjust_compensatory";
  const allowed =
    can(permission, ["ORGANIZATION"]) && account?.employeeId !== id && !closed;
  const amount = (n: number) => (annual ? n + " ngày" : seconds(n));
  const reversed = new Set(data?.map((e) => e.reversedEntry));
  const reverse =
    edit && edit !== "new" && entryAction(edit, annual, reversed) === "reverse";
  const title = reverse
    ? "Đảo giao dịch"
    : annual
      ? "Điều chỉnh quỹ"
      : "Giảm nghỉ bù";
  return (
    <>
      <div className="ws-tools">
        <h3>Lịch sử biến động</h3>
        {annual && allowed && data && (
          <button
            className="button button-secondary"
            onClick={() => set("new")}
          >
            Điều chỉnh quỹ
          </button>
        )}
      </div>
      {state}
      {data && !data.length && <p>Chưa có giao dịch.</p>}
      {data?.slice(page * 10, page * 10 + 10).map((r) => {
        const action = entryAction(r, annual, reversed);
        return (
          <details key={r.entryNo}>
            <summary>
              #{r.entryNo} · {names[r.kind] ?? r.kind} ·{" "}
              {r.amount > 0 ? "+" : ""}
              {amount(r.amount)} · Còn {amount(r.availableAfter)}
            </summary>
            <p>
              Ngày nghiệp vụ {date(r.businessDate)} · Ghi nhận{" "}
              {timestamp(r.recordedAt)}
            </p>
            <p>Lý do · {r.reason}</p>
            {r.reversedEntry && <p>Đảo giao dịch #{r.reversedEntry}</p>}
            {r.sourceEntry && <p>Nguồn #{r.sourceEntry}</p>}
            {reversed.has(r.entryNo) && <p>Đã đảo</p>}
            {allowed && action && (
              <button className="text-button" onClick={() => set(r)}>
                {action === "reverse" ? "Đảo giao dịch" : "Giảm nghỉ bù"}
              </button>
            )}
          </details>
        );
      })}
      {data && data.length > 10 && (
        <div className="ws-tools">
          <button
            className="text-button"
            disabled={!page}
            onClick={() => turn(page - 1)}
          >
            Trước
          </button>
          <span>Trang {page + 1}</span>
          <button
            className="text-button"
            disabled={(page + 1) * 10 >= data.length}
            onClick={() => turn(page + 1)}
          >
            Sau
          </button>
        </div>
      )}
      {edit && allowed && (
        <Command
          title={title + " · Nhân viên #" + id}
          close={() => set(undefined)}
          done={done}
          submit={async (f, requestKey, reason) => {
            const common = {
              requestKey,
              reason,
              evidenceAssetId: Number(field(f, "asset")),
            };
            if (annual) {
              const days = Number(field(f, "days"));
              if (edit === "new" && !days)
                throw new Error("Số ngày điều chỉnh phải khác 0.");
              const result = await post<{ entryNo: number; available: number }>(
                url + (edit === "new" ? "/adjustments" : "/reversals"),
                {
                  ...common,
                  ...(edit === "new"
                    ? { days, businessDate: field(f, "day") }
                    : { entryNo: edit.entryNo }),
                },
              );
              return (
                title +
                " thành công · Giao dịch #" +
                result.entryNo +
                " · Khả dụng " +
                amount(result.available)
              );
            }
            if (edit === "new") throw new Error("Cần chọn giao dịch nguồn.");
            const result = await post<{ availableSeconds: number }>(
              url + "/adjustments",
              {
                ...common,
                sourceEntry: edit.entryNo,
                deltaSeconds: reverse
                  ? -edit.amount
                  : -Number(field(f, "seconds")),
              },
            );
            return (
              title +
              " thành công · Khả dụng " +
              amount(result.availableSeconds)
            );
          }}
        >
          {edit === "new" ? (
            <>
              <label>
                Ngày nghiệp vụ
                <DateTimeField name="day" required />
              </label>
              <label>
                Số ngày tăng (+) hoặc giảm (−)
                <input
                  type="number"
                  name="days"
                  step="0.5"
                  min="-99999999.5"
                  max="99999999.5"
                  required
                />
              </label>
            </>
          ) : (
            <>
              <p>
                Giao dịch #{edit.entryNo} · {amount(edit.amount)}
              </p>
              {reverse ? (
                <Alert type="warning">
                  Ghi giao dịch ngược {amount(-edit.amount)} và giữ nguyên lịch
                  sử gốc.
                </Alert>
              ) : (
                <label>
                  Thời lượng giảm (giây)
                  <input
                    type="number"
                    name="seconds"
                    min="0.000000000001"
                    step="any"
                    max={edit.amount}
                    required
                  />
                </label>
              )}
            </>
          )}
          <label>
            ID minh chứng đã lưu
            <input
              name="asset"
              type="number"
              min="1"
              max={Number.MAX_SAFE_INTEGER}
              required
            />
          </label>
        </Command>
      )}
    </>
  );
}
