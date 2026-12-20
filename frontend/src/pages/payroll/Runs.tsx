import { Finance } from "./Finance";
import { Reconcile } from "./Reconcile";
import { Issues } from "./Issues";
import { Workflow } from "./Workflow";
import { Breakdown, RunDetail, type Detail } from "./Breakdown";
import { EmployeeResultDetail } from "./EmployeeResultDetail";
import { useEffect, useRef, useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { Alert, EmptyState, TableScroll } from "../../components/Common";
import { organizationScope } from "../../routes/permissions";
import { Command } from "../attendance/Command";
import { post, useData } from "../my-attendance/data";
import { timestamp } from "../../utils/localDateTime";
import { labels, money, type Context } from "./model";
import {
  canExecute,
  defaultRun,
  sameRunReview,
  matches,
  type History,
  type Employee,
  type Run,
  type Header,
  type Totals,
  type Preview,
  type Receipt,
} from "./runModel";
const runLabel = (status: string) => status === "SUPERSEDED" ? "Đã thay thế" : labels[status] ?? status;
const total = (value: number | null | undefined) => value == null ? "—" : money(value);

export function Runs({ ctx, reconciliationEmployee }: { ctx: Context; reconciliationEmployee?: number }) {
  const [pages, page] = useState<number[]>([]);
  const [selected, select] = useState<number>();
  const [revision, reload] = useState(0);
  const reviewHeading = useRef<HTMLHeadingElement>(null);
  const cursor = pages.at(-1);
  const { state, data } = useData<History>(
    ctx.path + "/runs" + (cursor == null ? "" : "?beforeVersion=" + cursor), revision,
  );
  const h = data?.period;
  if (!h || !data) return state;
  if (h.periodId !== ctx.period.id || h.status !== ctx.period.status)
    return <Alert>Kỳ đã thay đổi. Tải lại kỳ để xem phiên bản mới.</Alert>;
  const row = data.items.find((run) => run.id === selected) ?? defaultRun(data);
  const next = data.nextBeforeVersion;
  return (
    <section className="pr-periods" aria-label="Kết quả tính lương">
      <div className="ws-tools">
        <h3>Kết quả tính lương</h3>
        <button type="button" className="text-button" onClick={() => reload((n) => n + 1)}>Tải lại kết quả</button>
      </div>
      {!row && <dl className="pr-period-facts pr-source-cards">
        <div><dt>Lần tính hiện hành</dt><dd>{h.currentRunId == null ? "—" : "#" + h.currentRunId}</dd></div>
        <div><dt>Lần tính được chọn của kỳ</dt><dd>{h.selectedRunId == null ? "—" : "#" + h.selectedRunId}</dd></div>
        <div><dt>Bản chụp đang dùng của kỳ</dt><dd>{h.snapshotId == null ? "Chưa khóa" : `#${h.snapshotId} · Phiên ${h.snapshotVersion}`}</dd></div>
      </dl>}
      {!row && <EmptyState title="Chưa có lần tính chính thức."
        description={h.status === "OPEN" ? "Kiểm tra nguồn và khóa đầu vào trước khi tính lương." : "Kết quả sẽ xuất hiện sau lần tính chính thức."} />}
      {row && <section className="pr-periods" aria-label="Phiên kết quả đang xem">
        <div className="ws-tools">
          <h4 tabIndex={-1} ref={reviewHeading}>Phiên kết quả đang xem</h4>
          <label>Phiên tính lương
            <select value={row.id} onChange={(event) => select(Number(event.target.value))}>
              {data.items.map((run) => <option value={run.id} key={run.id}>
                Phiên {run.version} · {runLabel(run.status)} · #{run.id}
              </option>)}
            </select>
          </label>
        </div>
        <RunReview key={"review:" + row.id} ctx={ctx} header={h} row={row} revision={revision} />
        <Workflow key={"workflow:" + row.id} ctx={ctx} h={h} r={row} />
      </section>}
      {data.items.length > 0 && <section className="pr-periods" aria-label="Lịch sử tính chính thức">
        <h3>Lịch sử tính chính thức</h3>
        <div className="pr-period-table"><TableScroll label="Các phiên tính chính thức"><table>
          <thead><tr><th scope="col">Phiên tính</th><th scope="col">Trạng thái</th><th scope="col">Bản chụp</th>
            <th scope="col">Thời điểm / Người tính</th><th scope="col">Thao tác</th></tr></thead>
          <tbody>{data.items.map((run) => <tr key={run.id} className={row?.id === run.id ? "pr-transition-current" : undefined}>
            <th scope="row">Phiên {run.version}<small>Lần tính #{run.id}</small></th>
            <td>{runLabel(run.status)}<small>{run.current && run.selected ? "Hiện hành · Được chọn của kỳ"
              : run.current ? "Hiện hành" : run.selected ? "Được chọn của kỳ" : "Lịch sử"}</small>
              {!run.complete && <small>Chưa xác minh đủ dấu vết tính</small>}</td>
            <td>#{run.snapshotId} · Phiên {run.snapshotVersion}</td>
            <td>{timestamp(run.calculatedAt)}<small>Tài khoản #{run.calculatedById}</small></td>
            <td><button type="button" className="text-button" aria-label={`Xem phiên ${run.version}`}
              aria-pressed={row?.id === run.id} onClick={() => { select(run.id); reviewHeading.current?.focus(); }}>
              {row?.id === run.id ? "Đang xem" : "Xem phiên"}</button></td>
          </tr>)}</tbody>
        </table></TableScroll></div>
      </section>}
      {(pages.length > 0 || next != null) && <div className="ws-tools">
        <button type="button" className="text-button" disabled={!pages.length}
          onClick={() => { select(undefined); page(pages.slice(0, -1)); }}>Trang phiên trước</button>
        <span aria-live="polite">Trang {pages.length + 1}</span>
        <button type="button" className="text-button" disabled={next == null}
          onClick={() => { if (next != null) { select(undefined); page([...pages, next]); } }}>Trang phiên sau</button>
      </div>}
      {!!h.snapshotId && !pages.length && (
        <Reconcile history={data} ctx={ctx} initialEmployee={reconciliationEmployee} />
      )}
      {h.selectedRunId && <Finance ctx={ctx} run={h.selectedRunId} />}
      <Issues ctx={ctx} run={h.currentRunId} />
      {canExecute(h) && !pages.length && (data.items.some((run) => run.snapshotId === h.snapshotId) ? (
        <Alert>Bản chụp đã được dùng. Vào Bản chụp, mở khóa rồi khóa lại trước khi tính phiên mới.</Alert>
      ) : <Calculation ctx={ctx} h={h} />)}
    </section>
  );
}

function RunReview({ ctx, header, row, revision }: { ctx: Context; header: Header; row: Run; revision: number }) {
  const [employee, inspect] = useState<number>();
  const detailButton = useRef<HTMLButtonElement>(null);
  useEffect(() => { if (employee === undefined) detailButton.current?.focus(); }, [employee]);
  const { data, state } = useData<Detail>(ctx.path + "/runs/" + row.version, revision);
  const detail = data && sameRunReview(header, row, data) ? data : undefined;
  return <>
    {detail && employee !== undefined && <EmployeeResultDetail path={ctx.path} header={header}
      run={row} employee={employee} revision={revision} back={() => inspect(undefined)} />}
    <div className={employee !== undefined && detail ? undefined : "pr-periods"}
      hidden={employee !== undefined && !!detail}>
      {state}
      {data && !detail && <Alert>Kỳ hoặc phiên tính đã thay đổi. Tải lại kết quả để đối chiếu.</Alert>}
      {(!data || detail) && <>
        <dl className="pr-period-cards">
          <div className="panel"><dt>Tổng thu nhập</dt><dd>{total(row.gross)}</dd></div>
          <div className="panel"><dt>Tổng khấu trừ</dt><dd>{total(row.deductions)}</dd></div>
          <div className="panel"><dt>Tổng thực nhận</dt><dd>{total(row.net)}</dd></div>
          <div className="panel"><dt>Vấn đề đang chặn duyệt</dt><dd>{detail?.blockingIssueCount ?? "—"}</dd></div>
        </dl>
        <dl className="pr-period-facts pr-source-cards">
          <div><dt>Phiên đang xem</dt><dd>#{row.id} · Phiên {row.version} · {runLabel(row.status)}
            <small>Lần tính hiện hành {header.currentRunId == null ? "—" : "#" + header.currentRunId}</small>
            <small>Lần tính được chọn của kỳ {header.selectedRunId == null ? "—" : "#" + header.selectedRunId}</small>
          </dd></div>
          <div><dt>Phiên liền trước</dt><dd>{detail?.previousRun
            ? `Phiên ${detail.previousRun.version} · ${runLabel(detail.previousRun.status)}`
            : detail && row.version === 1 ? "Chưa có" : "—"}</dd></div>
          <div><dt>Bản chụp của phiên</dt><dd>#{row.snapshotId} · Phiên {row.snapshotVersion}</dd></div>
        </dl>
      </>}
      {detail && <>
        <EmployeeResults employees={detail.employees} inspect={(id, button) => {
          detailButton.current = button;
          inspect(id);
        }} />
        <div className="pr-period-table">
          <TableScroll label="Căn cứ tính theo khoản"><table>
            <thead><tr><th scope="col">Khoản</th><th scope="col">Nguồn tính</th></tr></thead>
            <tbody>
              <tr><th scope="row">Lương cơ bản</th><td>Giai đoạn lương có hiệu lực và phút công chuẩn toàn kỳ</td></tr>
              <tr><th scope="row">Phụ cấp</th><td>Ngày công đã chốt, ngày lịch hoặc phân bổ có hiệu lực theo từng loại</td></tr>
              <tr><th scope="row">Tiền tăng ca</th><td>Tăng ca trả tiền đã xác nhận, giờ làm việc thường thực tế và hệ số</td></tr>
              <tr><th scope="row">Thưởng KPI</th><td>Giá trị thưởng đã duyệt, theo phiên nguồn</td></tr>
              <tr><th scope="row">Thuế và bảo hiểm</th><td>Khoản người lao động đã được xác nhận</td></tr>
              <tr><th scope="row">Điều chỉnh</th><td>Chênh lệch theo nguồn đã duyệt khi áp dụng</td></tr>
            </tbody>
          </table></TableScroll>
        </div>
        <RunDetail data={detail} />
      </>}
    </div>
  </>;
}

const employeePageSize = 20;

function EmployeeResults({ employees, inspect }: {
  employees: Employee[]; inspect: (id: number, button: HTMLButtonElement) => void;
}) {
  const [search, find] = useState("");
  const [page, go] = useState(0);
  const rows = employees.filter((employee) => String(employee.employeeId).includes(search.trim().replace(/^#/, "")));
  return (
    <section className="pr-periods" aria-label="Nhân viên trong phiên tính">
      <div className="ws-tools">
        <h4>Nhân viên trong phiên tính ({employees.length})</h4>
        {employees.length > 0 && <label>Tìm theo ID nhân viên
          <input type="search" inputMode="numeric" value={search}
            onChange={(event) => { find(event.target.value); go(0); }} />
        </label>}
      </div>
      {rows.length ? <div className="pr-period-table"><TableScroll label="Kết quả lương theo nhân viên"><table>
        <thead><tr><th scope="col">Nhân viên</th><th scope="col">Thu nhập</th><th scope="col">Khấu trừ</th>
          <th scope="col">Thực nhận</th><th scope="col">Thao tác</th></tr></thead>
        <tbody>{rows.slice(page * employeePageSize, (page + 1) * employeePageSize).map((employee) => (
          <tr key={employee.employeeId}><th scope="row">#{employee.employeeId}</th>
            <td>{total(employee.gross)}</td><td>{total(employee.deductions)}</td><td>{total(employee.net)}</td>
            <td><button type="button" className="text-button" aria-label={`Xem chi tiết nhân viên #${employee.employeeId}`}
              onClick={(event) => inspect(employee.employeeId, event.currentTarget)}>Xem chi tiết</button></td></tr>
        ))}</tbody>
      </table></TableScroll></div> : <EmptyState title="Chưa có nhân viên phù hợp"
        description={employees.length ? "Đổi ID để tìm trong phiên đang xem." : "Phiên này chưa có kết quả theo nhân viên."} />}
      {rows.length > employeePageSize && <div className="ws-tools">
        <button type="button" className="text-button" disabled={page === 0} onClick={() => go(page - 1)}>Trang nhân viên trước</button>
        <span aria-live="polite">Trang {page + 1}/{Math.ceil(rows.length / employeePageSize)}</span>
        <button type="button" className="text-button" disabled={(page + 1) * employeePageSize >= rows.length}
          onClick={() => go(page + 1)}>Trang nhân viên sau</button>
      </div>}
    </section>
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
