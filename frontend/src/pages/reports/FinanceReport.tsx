import { useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { Alert, EmptyState, Pagination, TableScroll } from "../../components/Common";
import { formatNumber } from "../../utils/format";
import { useData } from "../my-attendance/data";
import { day, instant, label, money } from "../payroll-finance/model";
import { financeReportPath, financeReportDrilldown, type FinanceFacts, type FinanceReportData } from "./financeReportModel";
import { ReportContext, ReportPending } from "./ReportState";

export function FinanceReportPanel() {
  const [params] = useSearchParams();
  const initial = params.get("financePeriodId") ?? "";
  const [period, edit] = useState(initial);
  const [query, search] = useState<{ period: string; revision: number } | undefined>(financeReportPath(initial) ? { period: initial, revision: 0 } : undefined);
  const [page, turn] = useState(0);
  const [error, fail] = useState("");
  return <section className="panel ws-panel report-workspace" aria-label="Báo cáo thanh toán Tài chính">
    <h2>Thanh toán và đối soát Tài chính</h2>
    <p className="report-note">Nguồn là phiếu của lần tính lương đã duyệt đang được chọn. Báo cáo chỉ đọc, không thực hiện chuyển tiền hoặc đóng kỳ.</p>
    <form className="report-filters report-query" onSubmit={e => {
      e.preventDefault(); fail(""); turn(0);
      if (!financeReportPath(period)) { search(undefined); fail("Nhập ID kỳ lương hợp lệ."); return; }
      search(previous => ({ period, revision: (previous?.revision ?? 0) + 1 }));
    }}>
      <label>ID kỳ lương<input name="financePeriodId" inputMode="numeric" required value={period} onChange={e => { edit(e.target.value); search(undefined); turn(0); fail(""); }} /></label>
      <button className="button button-primary">Xem báo cáo Tài chính</button>
    </form>
    {error && <Alert>{error}</Alert>}
    {query ? <Results key={query.period} period={query.period} revision={query.revision} page={page} turn={turn} />
      : <ReportContext period="Chưa chọn" scope="Theo các quyền đọc Tài chính được cấp" source="Sự kiện thanh toán và ledger đối soát" status="Chưa tra cứu" />}
  </section>;
}
function Counts({ value }: { value: Record<string, number> }) {
  if (!Object.keys(value).length) return <>Chưa có bản ghi</>;
  return <>{Object.entries(value).map(([state, count]) => <span key={state}>{label(state)}: {formatNumber(count)}<br /></span>)}</>;
}
function Facts({ facts }: { facts: FinanceFacts }) {
  return <dl className="report-context report-metrics">
    <div><dt>Tiền vào đã đối soát</dt><dd>{money(facts.reconciledIncoming)}</dd></div>
    <div><dt>Tiền đảo đã đối soát</dt><dd>{money(facts.reconciledReversals)}</dd></div>
    <div><dt>SUCCESS chưa đối soát</dt><dd>{formatNumber(facts.unreconciledSuccesses)}</dd></div>
    <div><dt>Còn phải trả trên tập phiếu</dt><dd>{facts.outstanding.state === "AVAILABLE" ? money(facts.outstanding.amount) : "Chưa đủ nguồn xác minh"}</dd></div>
  </dl>;
}
function Results({ period, revision, page, turn }: { period: string; revision: number; page: number; turn: (page: number) => void }) {
  const { data, state, failed, errorStatus } = useData<FinanceReportData>(financeReportPath(period, page) ?? null, revision);
  if (!data) return <ReportPending source="Sự kiện Tài chính gốc" failed={failed} status={errorStatus} state={state} />;
  return <>
    <ReportContext period={`ID ${data.periodId}`} scope="Trong phạm vi được cấp" source={`Ngày ${day(data.businessDate)} · ${data.timezone}`}
      status={`${formatNumber(data.total)} phiếu · ${instant(data.observedAt)}`} />
    <Facts facts={data.totals} />
    {data.totals.outstanding.state !== "AVAILABLE" && <Alert type="info">Nguồn nghĩa vụ lương chưa được xác minh đầy đủ. Các sự kiện đã ghi nhận bên dưới không tự xác nhận công nợ hiện tại.</Alert>}
    <p className="report-note">Số giao dịch và số bút toán đối soát được đếm riêng. Tổng phản ánh toàn tập phiếu được xem trong kỳ, không chỉ trang này. Phiên bản chỉ dẫn, ngoại lệ và sự kiện cung cấp không phải số hồ sơ đang hiệu lực; đã duyệt hoặc đã chuẩn bị không đồng nghĩa đã ghi nhận vào kỳ đích hoặc đã giao phiếu.</p>
    {data.items.length ? <TableScroll label="Thanh toán và đối soát theo phiếu"><table><thead><tr>
      <th>Nhân viên / nguồn</th><th>Giao dịch</th><th>Đối soát</th><th>Chỉ dẫn / ngoại lệ</th><th>Cung cấp bảo mật</th><th>Còn phải trả</th><th>Chi tiết</th>
    </tr></thead><tbody>{data.items.map(row => <tr key={row.payslipId}>
      <td>{row.employeeName}<small>{row.employeeCode} · Run {row.runId} v{row.runVersion}<br />Snapshot {row.snapshotId} v{row.snapshotVersion}</small></td>
      <td><Counts value={row.attempts} /></td><td><Counts value={row.reconciliations} /></td>
      <td>{formatNumber(row.instructionRevisions)} phiên bản chỉ dẫn<br /><Counts value={row.closeExceptionVersions} /></td>
      <td><Counts value={row.deliveryEvents} /></td>
      <td>{row.outstanding.state === "AVAILABLE" ? money(row.outstanding.amount) : "Chưa khả dụng"}</td>
      <td><Link to={financeReportDrilldown({ ...row, periodId: data.periodId })}>Xem nguồn</Link></td>
    </tr>)}</tbody></table></TableScroll> : <EmptyState title="Không có bản ghi trên trang này" description="Chưa có phiếu phù hợp với kỳ, trang và phạm vi được cấp." />}
    {(data.page > 0 || (data.page + 1) * data.size < data.total) && <Pagination label="Phân trang báo cáo Tài chính"
      onPrevious={data.page > 0 ? () => turn(data.page - 1) : undefined}
      onNext={(data.page + 1) * data.size < data.total ? () => turn(data.page + 1) : undefined}>Trang {formatNumber(data.page + 1)}</Pagination>}
  </>;
}
