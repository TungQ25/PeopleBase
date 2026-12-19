import { useState } from "react";
import { Alert, EmptyState, Pagination, TableScroll } from "../../components/Common";
import { timestamp } from "../../utils/localDateTime";
import { field } from "../attendance/field";
import { useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { url, type Period } from "../payroll/model";
import { AssignmentEmployee } from "./AssignmentEditor";
import { names } from "./model";

type Query = { employee: number; period: number; purpose: string };
type Document = { revision: number; operation: "PUBLISH" | "REPLACE" | "WITHDRAW"; templateVersion: string;
  recordedAt: string; actorId: number | null };
type Version = { payslipId: number; employeeId: number; periodId: number; periodCode: string; runVersion: number;
  snapshotVersion: number; selected: boolean; periodStart: string; periodEnd: string; latestDocument: Document };
type History = { items: Version[]; nextBeforeRunVersion: number | null };
type Line = { id: number; component: string; direction: string; amount: string; rate: string | null;
  sourceReferenceId: number; sourceKind: string };
type Detail = { version: Version; currency: string; standardMinutes: number | null; payableMinutes: number;
  gross: string; deductions: string; net: string; items: Line[]; documents: Document[]; nextBeforeDocumentRevision: number | null };
const documentLabels = { PUBLISH: "Phát hành", REPLACE: "Thay bản phát hành", WITHDRAW: "Thu hồi" };
const sourceLabels: Record<string, string> = {
  COMPENSATION: "Quyết định mức hưởng", PAID_OT: "Tăng ca hưởng tiền", KPI_BONUS: "Thưởng KPI đã duyệt",
  MANUAL: "Khoản nhập tay đã xác nhận", DEDUCTION: "Đầu vào khấu trừ đã xác nhận",
};
const stateOf = (document: Document) => document.operation === "WITHDRAW" ? "Đã thu hồi" : "Đã phát hành";
const money = (text: string) => BigInt(text).toLocaleString("vi-VN") + " ₫";

export function PublishedHistory({ pickPeriod }: { pickPeriod: boolean }) {
  const periods = useData<Period[]>(pickPeriod ? url : null);
  const [query, search] = useState<Query>();
  return <section className="pp-catalog" aria-label="Lịch sử phiếu đã phát hành">
    <h2>Lịch sử phiếu đã phát hành</h2>
    <form className="panel pp-history-form" onChange={() => search(undefined)} onSubmit={(event) => {
      event.preventDefault();
      const data = new FormData(event.currentTarget);
      search({ employee: Number(field(data, "employee")), period: Number(field(data, "period")), purpose: field(data, "purpose") });
    }}>
      <AssignmentEmployee />
      <div className="pp-assignment-form-grid">
        <label>{pickPeriod ? "Kỳ lương" : "ID kỳ lương"}
          {pickPeriod ? <select name="period" required defaultValue="" disabled={!periods.data?.length}>
            <option value="">Chọn kỳ lương</option>
            {periods.data?.map((row) => <option key={row.id} value={row.id}>
              {row.displayName || row.code} · {date(row.startDate).slice(3)}
            </option>)}
          </select> : <input name="period" type="number" required min="1" max={Number.MAX_SAFE_INTEGER} />}
        </label>
        <label>Mục đích tra cứu<input name="purpose" required pattern=".*\S.*" maxLength={2000} /></label>
      </div>
      {periods.state}
      <div><button type="submit" className="button button-primary" disabled={pickPeriod && !periods.data?.length}>Tra cứu lịch sử</button></div>
    </form>
    <Alert type="info">Phiếu hiển thị số tiền theo bản chụp đã duyệt. Lượt tra cứu được ghi nhật ký theo mục đích.</Alert>
    {query && <Versions key={JSON.stringify(query)} query={query} />}
  </section>;
}

function Versions({ query }: { query: Query }) {
  const [pages, page] = useState<number[]>([]);
  const [selected, select] = useState<number>();
  const base = url + "/" + query.period + "/employees/" + query.employee + "/payslips/published-history";
  const params = new URLSearchParams({ purpose: query.purpose, limit: "12" });
  if (pages.length) params.set("beforeRunVersion", String(pages.at(-1)));
  const { data, state } = useData<History>(base + "?" + params);
  const selectedRow = data?.items.find((row) => row.runVersion === selected);
  return <>
    {state}
    {data && (data.items.length ? <div className="panel pp-catalog-table">
      <TableScroll label="Các lần tính có phiếu đã phát hành">
        <table>
          <thead><tr><th scope="col">Phiếu / Lần tính</th><th scope="col">Bản chụp</th><th scope="col">Tài liệu</th></tr></thead>
          <tbody>{data.items.map((row) => <tr key={row.payslipId}>
            <td><button type="button" className="text-button" aria-expanded={selected === row.runVersion}
              onClick={() => select(selected === row.runVersion ? undefined : row.runVersion)}>
              Phiếu #{row.payslipId} · Lần tính v{row.runVersion}
            </button><small>{row.periodCode} · {date(row.periodStart)} – {date(row.periodEnd)}</small></td>
            <td>Phiên {row.snapshotVersion}{row.selected && <small>Lần tính được chọn</small>}</td>
            <td>{stateOf(row.latestDocument)} · Phiên {row.latestDocument.revision}
              <small>{timestamp(row.latestDocument.recordedAt)}</small></td>
          </tr>)}</tbody>
        </table>
      </TableScroll>
    </div> : <EmptyState title="Chưa có phiếu đã phát hành"
      description="Kiểm tra nhân viên và kỳ đã chọn." />)}
    {data && (!!pages.length || data.nextBeforeRunVersion !== null) && <Pagination label="Trang lịch sử phiếu"
      onPrevious={pages.length ? () => { select(undefined); page(pages.slice(0, -1)); } : undefined}
      onNext={data.nextBeforeRunVersion == null ? undefined : () => { select(undefined); page([...pages, data.nextBeforeRunVersion!]); }}>
      Trang {pages.length + 1}
    </Pagination>}
    {selectedRow && <VersionDetails key={selectedRow.payslipId} row={selectedRow} path={base + "/" + selectedRow.runVersion}
      purpose={query.purpose} />}
  </>;
}

function VersionDetails({ row, path, purpose }: { row: Version; path: string; purpose: string }) {
  const [pages, page] = useState<number[]>([]);
  const params = new URLSearchParams({ purpose });
  if (pages.length) params.set("beforeDocumentRevision", String(pages.at(-1)));
  const { data, state } = useData<Detail>(path + "?" + params);
  if (!data) return state;
  const v = data.version;
  if (v.payslipId !== row.payslipId || v.runVersion !== row.runVersion || v.employeeId !== row.employeeId || v.periodId !== row.periodId)
    return <Alert>Phiếu trả về không khớp với phiên đã chọn. Vui lòng tra cứu lại.</Alert>;
  const baseRates = [...new Set(data.items.flatMap((line) => line.component === "BASE_SALARY" && line.rate ? [line.rate] : []))];
  return <section className="pp-catalog" aria-label="Chi tiết phiếu đã phát hành">
    <h2>Phiếu #{v.payslipId} · Nhân viên #{v.employeeId} · {v.periodCode}</h2>
    <dl className="panel pp-catalog-facts">
      <div><dt>Phiên chốt</dt><dd>Lần tính v{v.runVersion} · Bản chụp v{v.snapshotVersion}<small>{stateOf(v.latestDocument)}</small></dd></div>
      <div><dt>Phút công chuẩn</dt><dd>{data.standardMinutes?.toLocaleString("vi-VN") ?? "—"}</dd></div>
      <div><dt>Phút tính lương</dt><dd>{data.payableMinutes.toLocaleString("vi-VN")}</dd></div>
      <div><dt>Mức lương tháng đã chốt</dt><dd>{baseRates.length ? baseRates.map(money).join(" · ") : "—"}</dd></div>
    </dl>
    <div className="panel pp-catalog-table">
      <TableScroll label="Khoản tiền theo bản chụp đã duyệt">
        <table>
          <thead><tr><th scope="col">Khoản</th><th scope="col">Số tiền ({data.currency})</th><th scope="col">Nguồn lịch sử</th></tr></thead>
          <tbody>
            {data.items.map((line) => <tr key={line.id}>
              <th scope="row">{names[line.component] ?? line.component}<small>{line.direction === "DEDUCTION" ? "Khấu trừ" : "Thu nhập"}</small></th>
              <td>{money(line.amount)}</td><td>{sourceLabels[line.sourceKind] ?? line.sourceKind} · #{line.sourceReferenceId}</td>
            </tr>)}
            {([["Tổng thu nhập", data.gross], ["Tổng khấu trừ", data.deductions], ["Thực nhận", data.net]]).map(([label, amount]) =>
              <tr key={label}><th scope="row">{label}</th><td><strong>{money(amount)}</strong></td><td>Bản chụp v{v.snapshotVersion}</td></tr>)}
          </tbody>
        </table>
      </TableScroll>
    </div>
    <h3>Phiên bản tài liệu</h3>
    <div className="panel pp-catalog-table">
      <TableScroll label="Lịch sử phát hành tài liệu">
        <table>
          <thead><tr><th scope="col">Phiên / Thao tác</th><th scope="col">Thời điểm</th><th scope="col">Tài khoản</th></tr></thead>
          <tbody>{data.documents.map((document) => <tr key={document.revision}>
            <th scope="row">Phiên {document.revision} · {documentLabels[document.operation]}<small>{document.templateVersion}</small></th>
            <td>{timestamp(document.recordedAt)}</td><td>{document.actorId == null ? "—" : "#" + document.actorId}</td>
          </tr>)}</tbody>
        </table>
      </TableScroll>
    </div>
    {(pages.length > 0 || data.nextBeforeDocumentRevision !== null) && <Pagination label="Trang tài liệu đã lưu"
      onPrevious={pages.length ? () => page(pages.slice(0, -1)) : undefined}
      onNext={data.nextBeforeDocumentRevision == null ? undefined : () => page([...pages, data.nextBeforeDocumentRevision!])}>
      Trang {pages.length + 1}
    </Pagination>}
  </section>;
}
