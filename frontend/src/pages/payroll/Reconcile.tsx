import { useState } from "react";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes, organizationScope } from "../../routes/permissions";
import { Command } from "../attendance/Command";
import { post, useData } from "../my-attendance/data";
import { money, signed, type Context } from "./model";
import type { History } from "./runModel";
type Detection = {
  periodId: number;
  revision: number;
  snapshotId: number;
  runId: number | null;
  fingerprint: string;
  changes: {
    kind: string;
    employeeId: number | null;
    referenceId: number | null;
    code: string;
  }[];
};
type Result = {
  id: number;
  employeeId: number;
  targetPeriodId: number;
  revision: number;
  originalNet: number;
  correctedNet: number;
  signedNetDelta: number;
  blockers: string[];
  items: {
    number: number;
    component: string;
    originalAmount: number;
    correctedAmount: number;
    signedDelta: number;
  }[];
};
const names = {
  observations: "Ghi nhận kiểm tra",
  openings: "Mở lại để sửa nguồn",
  approved: "Lập đối soát sau duyệt",
};
export function Reconcile({
  ctx,
  history,
  initialEmployee,
}: {
  ctx: Context;
  history: History;
  initialEmployee?: number;
}) {
  const { can } = useAuth();
  const [open, show] = useState(initialEmployee != null),
    [op, set] = useState<keyof typeof names | null>(null),
    [result, save] = useState<Result | null>(null);
  const path = ctx.path + "/source-reconciliation",
    h = history.period;
  const { data: d, state } = useData<Detection>(open ? path : null);
  const id = h.selectedRunId ?? h.currentRunId;
  const run = history.items.find(
    (x) =>
      x.id === id &&
      x.snapshotId === h.snapshotId &&
      x.workflowVersion === 1 &&
      x.complete,
  );
  const allowed = can("payroll.reconcile_sources", nonSelfScopes);
  const valid =
    d &&
    d.periodId === h.periodId &&
    d.revision === h.revision &&
    d.snapshotId === h.snapshotId &&
    d.runId === id;
  function button(k: keyof typeof names) {
    return (
      <button className="button button-secondary" onClick={() => set(k)}>
        {names[k]}
      </button>
    );
  }
  return (
    <details className="pr-box" open={open} onToggle={(e) => show(e.currentTarget.open)}>
      <summary>Đối soát nguồn</summary>
      {state}
      {d && !valid && <p>Kỳ đã đổi. Tải lại trước khi đối soát.</p>}
      {valid && (
        <>
          <p>
            {d.changes.length
              ? "Thay đổi so với bản chụp v" + h.snapshotVersion
              : "Chưa phát hiện thay đổi nguồn."}
          </p>
          {d.changes.map((c, i) => (
            <p key={i}>
              {c.kind} · {c.code} · NV {c.employeeId ?? "—"} · Nguồn{" "}
              {c.referenceId ?? "—"}
            </p>
          ))}
          <div className="ws-tools">
            {allowed && button("observations")}
            {!h.selectedRunId &&
              !!d.changes.length &&
              (!id || run) &&
              can("payroll.recalculate", nonSelfScopes) &&
              can("payroll.unlock_input", organizationScope) &&
              button("openings")}
            {allowed &&
              run?.selected &&
              run.status === "APPROVED" &&
              button("approved")}
          </div>
          {op && (
            <Command
              title={names[op]}
              close={() => set(null)}
              done={(msg) => {
                if (msg) ctx.done(msg);
              }}
              submit={async (f, requestKey, reason) => {
                const base = { requestKey, reason };
                if (op === "approved" && run) {
                  const rates = f.getAll("amount").map((a, i) => {
                    const from = String(f.getAll("from")[i]),
                      toExclusive = String(f.getAll("to")[i]);
                    if (!from || !toExclusive || from >= toExclusive)
                      throw Error("Kiểm tra ngày áp dụng ở dòng " + (i + 1));
                    return {
                      from,
                      toExclusive,
                      rate: String(a),
                      compensationId: Number(f.getAll("comp")[i]),
                    };
                  });
                  const res = await post<Result>(path + "/approved", {
                    ...base,
                    rates,
                    originRunVersion: run.version,
                    employeeId: Number(f.get("employee")),
                    targetPeriodId: Number(f.get("target")),
                    expectedPreviousRevision: Number(f.get("prev")),
                    evidenceAssetId: Number(f.get("proof")),
                  });
                  save(res);
                  return "";
                }
                if (op === "openings") {
                  await post(path + "/openings", {
                    ...base,
                    expectedRevision: h.revision,
                    expectedSnapshotVersion: h.snapshotVersion,
                    expectedRunVersion: run?.version,
                    expectedFingerprint: d.fingerprint,
                  });
                  return "Đã mở lại. Kiểm tra nguồn và khóa lại đầu vào.";
                }
                const observed = await post<Detection>(path + "/observations", {
                  ...base,
                  expectedRevision: h.revision,
                });
                return (
                  "Đã kiểm tra · " +
                  observed.changes.length +
                  " thay đổi nguồn."
                );
              }}
            >
              {op === "approved" ? (
                <Rates employee={initialEmployee} />
              ) : (
                <p>
                  {op === "openings"
                    ? "Tách bản chụp hiện tại. Giữ lịch sử và mở khóa để sửa nguồn."
                    : "Ghi kết quả kiểm tra. Thay đổi trước duyệt có thể chặn tính lương."}
                </p>
              )}
            </Command>
          )}
        </>
      )}
      {result && (
        <div className="pr-box">
          <strong>
            Đối soát #{result.id} · Phiên {result.revision} · NV #
            {result.employeeId} → kỳ #{result.targetPeriodId}
          </strong>
          <p>
            Thực nhận {money(result.originalNet)} → {money(result.correctedNet)}{" "}
            · Chênh lệch {signed(result.signedNetDelta)}
          </p>
          {result.items.map((x) => (
            <p key={x.number}>
              {x.component} · {money(x.originalAmount)} →{" "}
              {money(x.correctedAmount)} · {signed(x.signedDelta)}
            </p>
          ))}
          {result.blockers.map((x) => (
            <p key={x}>Chặn · {x}</p>
          ))}
          <p>Ghi lại ID đối soát để bàn giao. Bảng gốc giữ nguyên.</p>
        </div>
      )}
    </details>
  );
}
function Rates({ employee }: { employee?: number }) {
  const [n, set] = useState(0);
  return (
    <>
      <p>
        Kỳ nhận phải sau kỳ gốc, đang mở và chưa từng khóa. Chỉ thêm mức lương
        khi có điều chỉnh.
      </p>
      <label>
        ID nhân viên
        <input required type="number" name="employee" min="1" defaultValue={employee} />
      </label>
      <label>
        ID kỳ nhận
        <input required type="number" name="target" min="1" />
      </label>
      <label>
        Phiên đối soát trước của nhân viên (lần đầu nhập 0)
        <input required type="number" name="prev" min="0" />
      </label>
      <label>
        ID chứng từ quyết định
        <input required type="number" name="proof" min="1" />
      </label>
      {Array.from({ length: n }, (_, i) => (
        <fieldset key={i}>
          <legend>Mức điều chỉnh {i + 1}</legend>
          <label>
            ID mức lương
            <input required type="number" name="comp" min="1" />
          </label>
          <label>
            Từ
            <DateTimeField name="from" required />
          </label>
          <label>
            Đến trước
            <DateTimeField name="to" required />
          </label>
          <label>
            Mức mới (đồng)
            <input
              required
              type="text"
              inputMode="numeric"
              pattern="[0-9]{1,18}"
              name="amount"
            />
          </label>
        </fieldset>
      ))}
      {n < 100 && (
        <button
          type="button"
          className="text-button"
          onClick={() => set(n + 1)}
        >
          Thêm mức điều chỉnh
        </button>
      )}
      {!!n && (
        <button
          type="button"
          className="text-button"
          onClick={() => set(n - 1)}
        >
          Bỏ dòng cuối
        </button>
      )}
    </>
  );
}
