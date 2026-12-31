import { useState } from "react";
import { Alert, EmptyState, Modal, Pagination, TableScroll } from "../../components/Common";
import { formatNumber } from "../../utils/format";
import { useData } from "../my-attendance/data";
import { day, label, money } from "../payroll-finance/model";
import { reportId, type AdjustmentReportData } from "./financeReportModel";
import { ReportContext, ReportPending } from "./ReportState";

export function FinanceAdjustmentReportPanel() {
  const [period, edit] = useState(""); const [basis, attribute] = useState<"ORIGIN" | "TARGET">("ORIGIN");
  const [query, search] = useState<{ period: string; basis: "ORIGIN" | "TARGET"; revision: number }>();
  const [page, turn] = useState(0); const [error, fail] = useState("");
  return <section className="panel ws-panel report-workspace" aria-label="Báo cáo Điều chỉnh Tài chính">
    <h2>Trạng thái điều chỉnh</h2>
    <p className="report-note">Mỗi bản ghi điều chỉnh chỉ đếm một lần theo kỳ gốc hoặc kỳ đích đã chọn. Đã duyệt không đồng nghĩa đã ghi nhận vào kỳ đích; báo cáo không thực hiện thao tác này.</p>
    <form className="report-filters report-query" onSubmit={e => {
      e.preventDefault(); fail(""); turn(0);
      if (!reportId(period)) { search(undefined); fail("Nhập ID kỳ lương hợp lệ."); return; }
      search(previous => ({ period, basis, revision: (previous?.revision ?? 0) + 1 }));
    }} onChange={() => { search(undefined); turn(0); fail(""); }}>
      <label>ID kỳ lương<input name="adjustmentPeriodId" required inputMode="numeric" value={period} onChange={e => edit(e.target.value)} /></label>
      <label>Cơ sở chọn kỳ<select name="adjustmentBasis" value={basis} onChange={e => attribute(e.target.value === "TARGET" ? "TARGET" : "ORIGIN")}>
        <option value="ORIGIN">Kỳ gốc</option><option value="TARGET">Kỳ đích</option></select></label>
      <button className="button button-primary">Xem báo cáo Điều chỉnh</button>
    </form>
    {error && <Alert>{error}</Alert>}
    {query ? <Results key={JSON.stringify([query, page])} {...query} page={page} turn={turn} />
      : <ReportContext period="Chưa chọn" scope="Theo quyền đọc Điều chỉnh được cấp" source="Bản ghi điều chỉnh và gói bàn giao bất biến" status="Chưa tra cứu" />}
  </section>;
}
function Results({ period, basis, revision, page, turn }: { period: string; basis: string; revision: number; page: number; turn: (page: number) => void }) {
  const [selected, select] = useState<AdjustmentReportData["items"][number]>();
  const path = `/api/reports/finance/adjustments?${new URLSearchParams({ periodId: period, basis, page: String(page), size: "20" })}`;
  const { data, state, failed, errorStatus } = useData<AdjustmentReportData>(path, revision);
  if (!data) return <ReportPending source="Điều chỉnh Tài chính" failed={failed} status={errorStatus} state={state} />;
  return <>
    <ReportContext period={`${data.basis === "ORIGIN" ? "Kỳ gốc" : "Kỳ đích"} ID ${data.periodId}`}
      scope="Được xem ở cả kỳ gốc, kỳ đích và hiện tại" source={`Ngày ${day(data.businessDate)} · ${data.timezone}`} status={`${formatNumber(data.total)} điều chỉnh`} />
    <dl className="report-context report-metrics">{Object.entries(data.counts).map(([state, count]) => <div key={state}><dt>{label(state)}</dt><dd>{formatNumber(count)}</dd></div>)}</dl>
    {data.items.length ? <TableScroll label="Điều chỉnh theo trạng thái"><table><thead><tr>
      <th>Điều chỉnh / nhân viên</th><th>Kỳ gốc → kỳ đích</th><th>Nguồn</th><th>Số tiền có dấu</th><th>Trạng thái</th><th>Chi tiết</th>
    </tr></thead><tbody>{data.items.map(row => <tr key={row.id}><td>#{row.id} · Nhân viên #{row.employeeId}</td>
      <td>{row.originPeriodId} → {row.targetPeriodId}</td><td>{label(row.sourceKind)}</td><td>{money(row.signedAmount)}</td><td>{label(row.status)}</td>
      <td><button type="button" className="text-button" onClick={() => select(row)}>Xem nguồn điều chỉnh</button></td></tr>)}</tbody></table></TableScroll>
      : <EmptyState title="Không có điều chỉnh trên trang này" description="Không có bản ghi phù hợp với kỳ, trang và phạm vi được cấp." />}
    {(data.page > 0 || (data.page + 1) * data.size < data.total) && <Pagination label="Phân trang báo cáo Điều chỉnh"
      onPrevious={data.page > 0 ? () => turn(data.page - 1) : undefined} onNext={(data.page + 1) * data.size < data.total ? () => turn(data.page + 1) : undefined}>Trang {formatNumber(data.page + 1)}</Pagination>}
    {selected && <Modal title="Nguồn điều chỉnh — chỉ đọc" onClose={() => select(undefined)}><dl className="report-context">
      {[["Phiếu điều chỉnh", selected.id], ["Lần tính gốc", selected.originRunId], ["Dòng lương gốc", selected.originItemId],
        ["Nguồn cũ", selected.oldSourceId], ["Nguồn mới", selected.newSourceId], ["Gói bàn giao", `${selected.handoverId} v${selected.handoverRevision}`],
        ["Dấu nguồn", selected.sourceFingerprint], ["Phiên bản đọc", selected.nativeVersion]].map(([name, value]) => <div key={name}><dt>{name}</dt><dd>{value}</dd></div>)}
    </dl></Modal>}
  </>;
}
