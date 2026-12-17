import { Ledger } from "./Ledger";
import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { useData, post } from "../my-attendance/data";
import type { EmployeeProps } from "./Assignments";
import { seconds } from "./units";
type Balance = {
  availableSeconds: number;
  pendingSeconds: number;
  usedSeconds: number;
};
type Source = {
  confirmationId: number;
  expectedSeconds: number;
  netSeconds: number;
  deltaSeconds: number;
};
export function Compensatory({ id, revision, done }: EmployeeProps) {
  const { can, account } = useAuth();
  const url = "/api/leave/employees/" + id + "/compensatory-balance";
  const { data, state } = useData<Balance>(url, revision);
  const [confirmation, set] = useState(0),
    [action, choose] = useState<"credits" | "reconciliations">(),
    [refresh, reload] = useState(0);
  const source = useData<Source>(
    confirmation
      ? url + "/reconciliation-source?confirmationId=" + confirmation
      : null,
    revision + refresh,
  );
  const s = source.data;
  const credit = can("leave.credit_compensatory", ["ORGANIZATION"]);
  const adjust = can("leave.adjust_compensatory", ["ORGANIZATION"]);
  const other = account?.employeeId !== id;
  return (
    <>
      {state}
      {data && (
        <>
          <h3>Quỹ nghỉ bù</h3>
          <div className="summary-grid">
            {Object.entries({
              "Khả dụng": data.availableSeconds,
              "Đang giữ chỗ": data.pendingSeconds,
              "Đã dùng": data.usedSeconds,
            }).map(([k, v]) => (
              <div key={k}>
                {k}
                <strong>{seconds(v)}</strong>
              </div>
            ))}
          </div>
          <form
            className="ws-tools"
            onSubmit={(e) => {
              e.preventDefault();
              set(Number(field(new FormData(e.currentTarget), "source")));
              reload((n) => n + 1);
            }}
          >
            <label>
              ID xác nhận tăng ca
              <input
                name="source"
                type="number"
                min="1"
                max={Number.MAX_SAFE_INTEGER}
                required
              />
            </label>
            <button className="button button-secondary">Kiểm tra nguồn</button>
          </form>
          {source.state}
          {s && (
            <>
              <p>
                Xác nhận #{s.confirmationId} · Theo nguồn{" "}
                {seconds(s.expectedSeconds)} · Đã ghi {seconds(s.netSeconds)} ·
                Chênh lệch {seconds(s.deltaSeconds)}
              </p>
              {other &&
                s.deltaSeconds !== 0 &&
                (s.deltaSeconds > 0 ? credit : adjust) && (
                  <button
                    className="button button-secondary"
                    onClick={() => choose("reconciliations")}
                  >
                    Đối soát chênh lệch
                  </button>
                )}
            </>
          )}
          {other && credit && (
            <button
              className="button button-primary"
              onClick={() => choose("credits")}
            >
              Ghi nhận nghỉ bù
            </button>
          )}
          <Ledger
            key={revision}
            id={id}
            revision={revision}
            done={done}
            url={url}
          />
          {action && (
            <Command
              title={
                (action === "credits"
                  ? "Ghi nhận nghỉ bù"
                  : "Đối soát chênh lệch") +
                " · Nhân viên #" +
                id
              }
              close={() => choose(undefined)}
              done={done}
              submit={async (f, requestKey, reason) => {
                const evidenceAssetId = Number(field(f, "asset"));
                const body = { requestKey, reason, evidenceAssetId };
                if (action === "credits") {
                  const r = await post<{
                    creditedSeconds: number;
                    entryNo: number;
                  }>(url + "/credits", {
                    ...body,
                    confirmationId: Number(field(f, "confirmation")),
                  });
                  return (
                    "Đã ghi " +
                    seconds(r.creditedSeconds) +
                    " · Giao dịch #" +
                    r.entryNo
                  );
                }
                if (!s) throw new Error("Cần kiểm tra lại nguồn.");
                const result = await post<{ deltaSeconds: number }>(
                  url + "/reconciliations",
                  {
                    ...body,
                    confirmationId: s.confirmationId,
                    expectedNetSeconds: s.netSeconds,
                    deltaSeconds: s.deltaSeconds,
                  },
                );
                return "Đã đối soát " + seconds(result.deltaSeconds);
              }}
            >
              {action === "credits" ? (
                <>
                  <label>
                    ID xác nhận tăng ca
                    <input
                      name="confirmation"
                      type="number"
                      min="1"
                      required
                      max={Number.MAX_SAFE_INTEGER}
                      defaultValue={confirmation || undefined}
                    />
                  </label>
                  <p>
                    Thời lượng được tính theo xác nhận tăng ca và chính sách tại
                    nguồn.
                  </p>
                </>
              ) : (
                s && (
                  <p>
                    Xác nhận #{s.confirmationId} · Ghi chênh lệch{" "}
                    {seconds(s.deltaSeconds)}
                  </p>
                )
              )}
              <label>
                ID minh chứng đã lưu
                <input
                  type="number"
                  name="asset"
                  required
                  min="1"
                  max={Number.MAX_SAFE_INTEGER}
                />
              </label>
            </Command>
          )}
        </>
      )}
    </>
  );
}
