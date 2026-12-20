import { useState } from "react";
import { ApiRequestError } from "../../api/client";
import { Alert, TableScroll } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { organizationScope } from "../../routes/permissions";
import { Command } from "../attendance/Command";
import { post, useData } from "../my-attendance/data";
import { Breakdown, type Detail } from "./Breakdown";
import { labels, money, signed, type Context } from "./model";
import { canCompareRuns, matches, type Header, type Preview, type Receipt, type Totals } from "./runModel";

function Amounts({ data }: { data: Totals }) {
  return (
    <dl className="pr-period-facts pr-source-cards">
      <div><dt>Tổng thu nhập</dt><dd>{money(data.gross)}</dd></div>
      <div><dt>Tổng khấu trừ</dt><dd>{money(data.deductions)}</dd></div>
      <div><dt>Thực nhận</dt><dd>{money(data.net)}</dd></div>
    </dl>
  );
}

export function RunCalculation({ ctx, header }: { ctx: Context; header: Header }) {
  const { can } = useAuth();
  const [attempt, tryCalculation] = useState(0);
  const [confirm, open] = useState(false);
  const [stale, invalidate] = useState(false);
  const allowed = can("payroll.run", organizationScope);
  const { data, state } = useData<Preview>(
    allowed && attempt
      ? ctx.path + "/calculation-preview?expectedSnapshotVersion=" + header.snapshotVersion
      : null,
    attempt,
  );
  if (!allowed) return null;
  const preview = data && matches(header, data) ? data : undefined;
  return (
    <section className="pr-periods" aria-label="Tính lương từ bản chụp">
      <div className="ws-tools">
        <h4>Tính lương từ bản chụp</h4>
        <button type="button" className="button button-secondary" disabled={stale}
          onClick={() => tryCalculation((n) => n + 1)}>
          {attempt ? "Tính thử lại" : "Tính thử"}
        </button>
      </div>
      {state}
      {data && !preview && <Alert>Kỳ hoặc bản chụp đã thay đổi. Hãy tải lại kỳ trước khi tính.</Alert>}
      {preview && (
        <section className="pr-box pr-periods" aria-label="Kết quả tính thử">
          <h4>Tính thử · Chưa ghi bảng lương</h4>
          <p>{preview.result.employees.length} nhân viên · Bản chụp #{preview.snapshotId} · Phiên {preview.snapshotVersion}</p>
          <Amounts data={preview.result} />
          <Breakdown employees={preview.result.employees} />
          <div><button type="button" className="button button-primary" disabled={stale}
            onClick={() => open(true)}>Tính chính thức</button></div>
          {stale && <Alert type="warning">Hãy tải lại kỳ và tính thử lại trước khi ghi.</Alert>}
        </section>
      )}
      {confirm && preview && (
        <Command title={"Tính chính thức · " + ctx.period.code} containerClassName="pr-period-dialog"
          close={() => open(false)} done={ctx.done} submitLabel="Ghi kết quả tính lương" submitDisabled={stale}
          submit={async (_, requestKey, reason) => {
            try {
              const receipt = await post<Receipt>(ctx.path + "/runs", {
                requestKey, reason, expectedRevision: header.revision, expectedSnapshotVersion: preview.snapshotVersion,
              });
              if (!receipt.accepted) {
                invalidate(true);
                throw Error("Chưa ghi bảng lương · " + (receipt.blocker ?? "Kiểm tra nguồn của bản chụp."));
              }
              return "Đã ghi lần tính #" + receipt.runId + " · Phiên " + receipt.runVersion;
            } catch (error) {
              if (error instanceof ApiRequestError && error.status === 409) invalidate(true);
              throw error;
            }
          }}>
          <dl className="pr-period-facts pr-source-cards">
            <div><dt>Trạng thái kỳ</dt><dd>{labels[header.status] ?? header.status}</dd></div>
            <div><dt>Bản chụp đã khóa</dt><dd>#{preview.snapshotId} · Phiên {preview.snapshotVersion}</dd></div>
            <div><dt>Phiên bộ tính</dt><dd>{preview.engineVersion}</dd></div>
            <div><dt>Dấu vân tay bản chụp</dt><dd><code>{preview.fingerprint}</code></dd></div>
          </dl>
          <Amounts data={preview.result} />
          <p className="pr-note">Ghi một phiên tính toàn kỳ và phiếu lương nháp. Bước duyệt và chi trả thực hiện riêng.</p>
          {stale && <Alert type="warning">Đóng hộp thoại và tải lại kỳ để kiểm tra nguồn.</Alert>}
        </Command>
      )}
    </section>
  );
}

const net = (amount: number | null) => amount === null ? "—" : money(amount);

export function RunComparison({ data }: { data: Detail }) {
  const { run, previousRun, differences } = data;
  if (!previousRun) return null;
  const valid = canCompareRuns(run, previousRun) && differences.every((row) => row.previousRunId === previousRun.id);
  return (
    <details className="pr-run-comparison">
      <summary>So sánh phiên {previousRun.version} với phiên {run.version}</summary>
      <div className="pr-periods">
        <dl className="pr-period-facts pr-source-cards">
          {[previousRun, run].map((side) => (
            <div key={side.id}>
              <dt>Phiên {side.version} · #{side.id}</dt>
              <dd>{side.status === "SUPERSEDED" ? "Đã thay thế" : labels[side.status] ?? side.status}
                <small>Bản chụp #{side.snapshotId} · Phiên {side.snapshotVersion}</small></dd>
            </div>
          ))}
        </dl>
        {valid ? (differences.length > 0 ? (
          <div className="pr-period-table"><TableScroll label="Chênh lệch giữa hai phiên tính"><table>
            <thead><tr><th scope="col">Nhân viên</th>
              <th scope="col">Thực nhận phiên {previousRun.version}</th><th scope="col">Thực nhận phiên {run.version}</th>
              <th scope="col">Chênh lệch thu nhập</th><th scope="col">Chênh lệch khấu trừ</th><th scope="col">Chênh lệch thực nhận</th></tr></thead>
            <tbody>{differences.map((row) => (
              <tr key={row.employeeId}><th scope="row">#{row.employeeId}
                {row.previousNet === null && <small>Mới trong phiên {run.version}</small>}
                {row.currentNet === null && <small>Vắng ở phiên {run.version}</small>}</th>
                <td>{net(row.previousNet)}</td><td>{net(row.currentNet)}</td>
                <td>{signed(row.grossDelta)}</td><td>{signed(row.deductionDelta)}</td><td>{signed(row.netDelta)}</td>
              </tr>
            ))}</tbody>
          </table></TableScroll></div>
        ) : <p>Hai phiên chưa có dòng kết quả nhân viên để đối chiếu.</p>) : (
          <Alert type="warning">Chưa đủ dấu vết để xác minh chênh lệch giữa hai phiên này.</Alert>
        )}
      </div>
    </details>
  );
}
