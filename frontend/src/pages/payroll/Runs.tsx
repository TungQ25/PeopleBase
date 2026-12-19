import { Finance } from "./Finance";
import { Reconcile } from "./Reconcile";
import { Issues } from "./Issues";
import { Workflow } from "./Workflow";
import { Breakdown, RunDetail } from "./Breakdown";
import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { Alert } from "../../components/Common";
import { organizationScope } from "../../routes/permissions";
import { Command } from "../attendance/Command";
import { post, useData } from "../my-attendance/data";
import { timestamp } from "../../utils/localDateTime";
import { labels, money, type Context } from "./model";
import {
  canExecute,
  matches,
  type History,
  type Header,
  type Totals,
  type Preview,
  type Receipt,
} from "./runModel";
export function Runs({ ctx, reconciliationEmployee }: { ctx: Context; reconciliationEmployee?: number }) {
  const [pages, page] = useState<number[]>([]);
  const { state, data } = useData<History>(
    ctx.path + "/runs" + (pages.length ? "?beforeVersion=" + pages.at(-1) : ""),
  );
  const h = data?.period;
  if (!h || !data) return state;
  if (h.periodId !== ctx.period.id || h.status !== ctx.period.status)
    return <Alert>Kỳ đã thay đổi. Tải lại để xem phiên bản mới.</Alert>;
  return (
    <>
      <h3>Bảng lương · Phiên kỳ {h.revision}</h3>
      <p>
        Bản chụp {h.snapshotVersion ? "v" + h.snapshotVersion : "chưa khóa"} ·
        Lần tính hiện hành {h.currentRunId ? "#" + h.currentRunId : "—"} · Đã
        chọn {h.selectedRunId ? "#" + h.selectedRunId : "—"}
      </p>
      {h.status === "OPEN" && (
        <p>Kiểm tra nguồn và khóa đầu vào trước khi tính lương.</p>
      )}
      {!!h.snapshotId && !pages.length && (
        <Reconcile history={data} ctx={ctx} initialEmployee={reconciliationEmployee} />
      )}
      {h.selectedRunId && <Finance ctx={ctx} run={h.selectedRunId} />}
      <Issues ctx={ctx} run={h.currentRunId} />
      {canExecute(h) &&
        !pages.length &&
        (data.items.some((i) => i.snapshotId === h.snapshotId) ? (
          <Alert>
            Bản chụp đã được dùng. Vào Bản chụp, mở khóa rồi khóa lại trước khi
            tính phiên mới.
          </Alert>
        ) : (
          <Calculation ctx={ctx} h={h} />
        ))}
      <h3>Lịch sử tính chính thức</h3>
      {!data.items.length && <p>Chưa có lần tính chính thức.</p>}
      {data.items.map((r) => (
        <div key={r.id} className="pr-box">
          <strong>
            #{r.id} · Phiên {r.version} ·{" "}
            {labels[r.status] ??
              (r.status === "SUPERSEDED" ? "Đã thay thế" : r.status)}{" "}
            {r.selected && " · Được chọn"} {r.current && " · Hiện hành"}
          </strong>
          <p>
            {timestamp(r.calculatedAt)} · Người tính #{r.calculatedById} · Bản
            chụp v{r.snapshotVersion}
          </p>
          <Amounts data={r} />
          <Workflow ctx={ctx} h={h} r={r} />
          <RunDetail ctx={ctx} row={r} />
        </div>
      ))}
      <div className="ws-tools">
        {!!pages.length && (
          <button
            className="text-button"
            onClick={() => page(pages.slice(0, -1))}
          >
            Trang trước
          </button>
        )}
        {data.nextBeforeVersion && (
          <button
            className="text-button"
            onClick={() => page([...pages, data.nextBeforeVersion!])}
          >
            Trang sau
          </button>
        )}
      </div>
    </>
  );
}
function Amounts({ data }: { data: Totals }) {
  return (
    <div className="summary-grid">
      <div>
        Thu nhập<strong>{money(data.gross)}</strong>
      </div>
      <div>
        Khấu trừ<strong>{money(data.deductions)}</strong>
      </div>
      <div>
        Thực nhận<strong>{money(data.net)}</strong>
      </div>
    </div>
  );
}
function Calculation({ ctx, h }: { ctx: Context; h: Header }) {
  const { can } = useAuth();
  const [preview, set] = useState(0),
    [open, show] = useState(false);
  const allowed = can("payroll.run", organizationScope);
  const { state, data } = useData<Preview>(
    allowed && preview
      ? ctx.path +
          "/calculation-preview?expectedSnapshotVersion=" +
          h.snapshotVersion
      : null,
    preview,
  );
  if (!allowed) return null;
  return (
    <>
      <div>
        <button
          className="button button-secondary"
          onClick={() => set((x) => x + 1)}
        >
          Tính thử
        </button>
      </div>
      {state}
      {data &&
        (matches(h, data) ? (
          <div className="pr-box">
            <strong>Tính thử · Chưa ghi bảng lương</strong>
            <p>
              {data.result.employees.length} nhân viên · Bản chụp #
              {data.snapshotId} · {data.engineVersion}
            </p>
            <Amounts data={data.result} />
            <Breakdown employees={data.result.employees} />
            <div>
              <button
                className="button button-primary"
                onClick={() => show(true)}
              >
                Tính chính thức
              </button>
            </div>
          </div>
        ) : (
          <Alert>Bản chụp không khớp. Hãy tải lại kỳ.</Alert>
        ))}
      {open && data && matches(h, data) && (
        <Command
          title={"Tính chính thức · " + ctx.period.code}
          close={() => show(false)}
          done={ctx.done}
          submit={async (_, requestKey, reason) => {
            const r = await post<Receipt>(ctx.path + "/runs", {
              requestKey,
              reason,
              expectedRevision: h.revision,
              expectedSnapshotVersion: h.snapshotVersion,
            });
            if (!r.accepted) throw Error("Chưa ghi bảng lương · " + r.blocker);
            return "Đã ghi lần tính #" + r.runId + " · Phiên " + r.runVersion;
          }}
        >
          <p>
            Ghi kết quả cho toàn kỳ theo bản chụp v{h.snapshotVersion}. Chưa
            duyệt hoặc chi trả.
          </p>
          <Amounts data={data.result} />
        </Command>
      )}
    </>
  );
}
