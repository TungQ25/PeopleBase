import { useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { Alert, EmptyState, Pagination, TableScroll } from "../../components/Common";
import { displayCode } from "../../locale/labels";
import { DateTimeField } from "../../components/DateTimeField";
import { formatNumber } from "../../utils/format";
import { useData } from "../my-attendance/data";
import { day, label } from "../payroll-finance/model";
import { statuses as contractStatuses, types as contractTypes } from "../contractView";
import { reviewLabels } from "../kpi-assignment/reviewModel";
import { bonusLabels } from "../kpi-bonus/bonusModel";
import { kpiLabels } from "../kpi-foundation/foundationModel";
import { ReportContext, ReportPending } from "./ReportState";
import { currentReportPath, currentReportDrilldown, type ReadReport, type ReportItem } from "./peopleReportModel";

export function PeopleReportPanel({ kind }: { kind: "people" | "contracts" }) {
  const [url] = useSearchParams();
  const initial = new URLSearchParams();
  for (const key of kind === "people" ? ["population", "status", "departmentId", "teamId"] : ["status", "timeState", "expiringSoon", "departmentId"])
    if (url.get(key)) initial.set(key, url.get(key)!);
  const [query, search] = useState(initial); const [page, turn] = useState(0); const [revision, reload] = useState(0);
  const { data, state, failed, errorStatus } = useData<ReadReport>(currentReportPath(kind, query, page), revision);
  const hr = kind === "people", title = hr ? "Nhân sự hiện tại" : "Hợp đồng hiện tại";
  return <section className="panel ws-panel report-workspace" aria-label={`Báo cáo ${title.toLowerCase()}`}>
    <h2>{title}</h2>
    <p className="report-note">{hr ? "Số người đang làm việc và còn quan hệ lao động được tính riêng từ trạng thái và phân công hiện tại, trong phạm vi được xem."
      : "Trạng thái lưu trữ và hiệu lực theo ngày được hiển thị riêng. Cảnh báo hết hạn dùng mốc 30 ngày đã duyệt tại H03."}</p>
    <form className="report-filters report-query" key={kind} onSubmit={e => {
      e.preventDefault(); const form = new FormData(e.currentTarget); const next = new URLSearchParams();
      for (const [key, value] of form) if (typeof value === "string" && value) next.set(key, value);
      search(next); turn(0); reload(n => n + 1);
    }}>
      <label>Trạng thái<select name="status" defaultValue={initial.get("status") ?? ""}>
        <option value="">Tất cả trạng thái được xem</option>
        {(hr ? ["ACTIVE", "PENDING_ONBOARDING", "TEMPORARILY_INACTIVE", "RESIGNED"] : ["DRAFT", "PENDING_EFFECTIVE", "ACTIVE", "EXPIRED", "TERMINATED", "CANCELLED"])
          .map(code => <option key={code} value={code}>{hr ? displayCode(code) : contractStatuses[code as keyof typeof contractStatuses]}</option>)}
      </select></label>
      {hr ? <label>Tập nhân sự<select name="population" defaultValue={initial.get("population") ?? "ALL"}>
        <option value="ALL">Tất cả hồ sơ được xem</option><option value="EMPLOYED">Còn quan hệ lao động</option><option value="ACTIVE">Đang làm việc đã nhận việc</option>
      </select></label> : <label>Hiệu lực theo ngày<select name="timeState" defaultValue={initial.get("timeState") ?? "ALL"}>
        <option value="ALL">Mọi trạng thái lưu trữ</option><option value="CURRENT_EFFECTIVE">ACTIVE đang trong hạn</option><option value="ACTIVE_PAST_END">ACTIVE đã qua ngày kết thúc</option>
      </select></label>}
      <label>Phòng ban<select name="departmentId" defaultValue={initial.get("departmentId") ?? ""}>
        <option value="">Các phòng ban được xem</option>
        {[...new Map((hr ? data?.options.units ?? [] : data?.options.departments ?? []).map(unit => [String(unit[hr ? "departmentId" : "id"]), unit])).values()]
          .map(unit => <option key={String(unit[hr ? "departmentId" : "id"])} value={String(unit[hr ? "departmentId" : "id"])}>{String(unit[hr ? "departmentName" : "name"])}</option>)}
      </select></label>
      {hr ? <label>Nhóm<select name="teamId" defaultValue={initial.get("teamId") ?? ""}><option value="">Các nhóm được xem</option>
        {(data?.options.units ?? []).filter(unit => unit.teamId).map(unit => <option key={String(unit.teamId)} value={String(unit.teamId)}>{String(unit.teamName)}</option>)}
      </select></label> : <label>Cảnh báo<select name="expiringSoon" defaultValue={initial.get("expiringSoon") ?? ""}><option value="">Không giới hạn</option><option value="true">ACTIVE hết hạn trong 30 ngày</option></select></label>}
      <label>Loại {hr ? "nhân sự" : "hợp đồng"}<select name={hr ? "employeeType" : "type"} defaultValue=""><option value="">Tất cả loại được xem</option>
        {(hr ? (data?.options.employeeTypes ?? []).map(t => String(t.code)) : ["PROBATION", "FIXED_TERM", "INDEFINITE_TERM"])
          .map(code => <option key={code} value={code}>{hr ? displayCode(code) : contractTypes[code as keyof typeof contractTypes]}</option>)}
      </select></label>
      <label>Tìm kiếm<input name="search" maxLength={100} placeholder={hr ? "Mã hoặc tên nhân viên" : "Mã hợp đồng hoặc danh tính được xem"} /></label>
      <button className="button button-primary">Tra cứu {title.toLowerCase()}</button>
    </form>
    {!data ? <ReportPending source={title} failed={failed} status={errorStatus} state={state} /> : <>
      <ReportContext period={`Ngày ${day(data.meta.businessDate)}`} scope="Tập dữ liệu được xem sau phân quyền" source={`${data.meta.timezone} · Cấu hình tổ chức r${data.meta.settingsRevision}`} status={`${formatNumber(data.total)} bản ghi`} />
      <ReportMetricCards data={data} metrics={hr ? [["total", "Hồ sơ trong bộ lọc"], ["activeHeadcount", "Đang làm việc"], ["employedHeadcount", "Còn quan hệ lao động"]]
        : [["total", "Hợp đồng trong bộ lọc"], ["currentlyEffective", "ACTIVE đang trong hạn"], ["expiringSoon", "Cảnh báo 30 ngày"], ["activePastEnd", "ACTIVE đã qua ngày kết thúc"]]} />
      <ReportCounts values={data.summary.statuses} title="Trạng thái lưu trữ" labeler={hr ? displayCode : value => contractStatuses[value as keyof typeof contractStatuses] ?? value} />
      {!hr && <ReportCounts values={data.summary.types} title="Loại hợp đồng" labeler={value => contractTypes[value as keyof typeof contractTypes] ?? value} />}
      {hr && <><Breakdown rows={data.breakdowns.departments ?? []} title="Phân bố theo phòng ban" /><Breakdown rows={data.breakdowns.teams ?? []} title="Phân bố theo nhóm" />
        <Alert type="info">Báo cáo này là ảnh hiện tại. Tra cứu headcount lịch sử riêng ở bên dưới; thiếu nguồn lịch sử không suy ngược số liệu. Tỷ lệ nghỉ việc chưa được mở.</Alert></>}
      {data.items.length ? <TableScroll label={`Chi tiết ${title.toLowerCase()}`} className="report-table"><table><thead><tr>
        <th>{hr ? "Nhân viên" : "Hợp đồng / nhân viên"}</th><th>Trạng thái / loại</th><th>Đơn vị hiện tại</th><th>{hr ? "Ngày thực nhận việc" : "Thời hạn đã thỏa thuận"}</th><th>Nguồn</th>
      </tr></thead><tbody>{data.items.map(item => <tr key={String(item[hr ? "employeeId" : "contractId"])}>
        <td>{!hr && <strong>{String(item.code)}</strong>}{String(item.employeeName ?? "Danh tính bị giới hạn")}<small>{String(item.employeeCode ?? "")}</small></td>
        <td>{hr ? displayCode(String(item.status)) : contractStatuses[item.status as keyof typeof contractStatuses]}<small>{hr ? displayCode(String(item.employeeType)) : contractTypes[item.type as keyof typeof contractTypes]}</small></td>
        <td>{String(item.departmentName ?? "Chưa có phân công được xem")}<small>{String(item.teamName ?? "")}</small></td>
        <td>{hr ? day(item.actualJoinDate as string | null) : `${day(item.startDate as string)} – ${item.endDate ? day(item.endDate as string) : "Không xác định thời hạn"}`}</td>
        <td>{currentReportDrilldown(kind, item) && <Link to={currentReportDrilldown(kind, item)!}>Xem nguồn</Link>}</td>
      </tr>)}</tbody></table></TableScroll> : <EmptyState title="Không có kết quả phù hợp" description="Truy vấn thành công; không có bản ghi phù hợp bộ lọc và phạm vi được cấp." />}
      <ReportPagination data={data} turn={turn} />
    </>}
    {hr && <details><summary>Headcount lịch sử theo ngày được chọn</summary><HistoricalHeadcountPanel /></details>}
  </section>;
}
interface HistoricalHeadcount {
  meta: ReadReport["meta"]; asOf: string; sourceTimezone: string | null; activeHeadcount: number | null; employedHeadcount: number | null;
  total: number | null; items: ReportItem[]; departments: ReportItem[]; teams: ReportItem[]; page: number; size: number; unavailableReason: string | null;
}
function HistoricalHeadcountPanel() {
  const [query, search] = useState<URLSearchParams>(), [page, turn] = useState(0), [revision, reload] = useState(0);
  const path = query ? `/api/reports/people/historical?${new URLSearchParams([...query, ["page", String(page)], ["size", "20"]])}` : null;
  const { data, state, failed, errorStatus } = useData<HistoricalHeadcount>(path, revision);
  return <section className="report-workspace" aria-label="Headcount lịch sử">
    <p className="report-note">Trạng thái và đơn vị tại ngày báo cáo; danh tính từ hồ sơ hiện tại được phân quyền. Chỉ trả số liệu khi đủ lịch sử trạng thái, phân công và cấu hình tổ chức cho toàn tập được xem.</p>
    <form className="report-filters report-query" onSubmit={e => { e.preventDefault(); const next = new URLSearchParams();for (const [key, value] of new FormData(e.currentTarget)) if (typeof value === "string" && value) next.set(key, value);search(next);turn(0);reload(v => v + 1); }}>
      <label>Ngày báo cáo<DateTimeField name="asOf" required /></label><label>ID phòng ban tại ngày báo cáo<input name="departmentId" inputMode="numeric" pattern="[1-9][0-9]*" /></label>
      <label>ID nhóm tại ngày báo cáo<input name="teamId" inputMode="numeric" pattern="[1-9][0-9]*" /></label><button className="button button-primary">Tra cứu headcount lịch sử</button>
    </form>
    {!query ? <p className="report-note">Chưa chọn ngày lịch sử; không mặc định ngày hoặc suy từ phân công hiện tại.</p> : !data ? <ReportPending source="Lịch sử trạng thái và phân công" failed={failed} status={errorStatus} state={state} />
      : data.meta.state !== "AVAILABLE" ? <Alert type="warning">Headcount lịch sử chưa khả dụng: chưa đủ lịch sử trạng thái, phân công hoặc cấu hình tổ chức để chứng minh toàn tập dữ liệu.</Alert> : <>
        <ReportContext period={day(data.asOf)} scope="Quyền bao phủ ngày báo cáo và hiện tại" source={`Khoảng trạng thái và phân công · ${data.sourceTimezone}`} status="Đã xác minh nguồn tại ngày báo cáo" />
        <dl className="report-context report-metrics"><div><dt>Đang làm việc tại ngày báo cáo</dt><dd>{data.activeHeadcount == null ? "Chưa khả dụng" : formatNumber(data.activeHeadcount)}</dd></div>
          <div><dt>Còn quan hệ lao động tại ngày báo cáo</dt><dd>{data.employedHeadcount == null ? "Chưa khả dụng" : formatNumber(data.employedHeadcount)}</dd></div></dl>
        <Breakdown rows={data.departments} title="Đơn vị tại ngày báo cáo" />
        {data.items.length ? <TableScroll label="Nguồn headcount lịch sử" className="report-table"><table><thead><tr><th>Danh tính hiện tại</th><th>Trạng thái tại ngày báo cáo</th><th>Đơn vị tại ngày báo cáo</th><th>Nguồn lịch sử</th></tr></thead><tbody>
          {data.items.map(item => <tr key={String(item.employeeId)}><td><Link to={`/employees/${String(item.employeeId)}`}>{String(item.employeeName)}</Link><small>{String(item.employeeCode)}</small></td>
            <td>{displayCode(String(item.status))}</td><td>{String(item.departmentName ?? "Không có đơn vị")} / {String(item.teamName ?? "")}</td><td>Khoảng trạng thái #{String(item.statusPeriodId)} · Phân công #{String(item.assignmentId)} v{String(item.assignmentVersion)}</td></tr>)}
        </tbody></table></TableScroll> : <EmptyState title="Không có nhân sự trong tập headcount được xem" description="Đây là tập rỗng đã được kiểm nguồn và quyền, không phải trường hợp thiếu lineage." />}
        {data.total != null && (data.page > 0 || (data.page + 1) * data.size < data.total) && <Pagination label="Phân trang lịch sử" onPrevious={data.page > 0 ? () => turn(data.page - 1) : undefined}
          onNext={(data.page + 1) * data.size < data.total ? () => turn(data.page + 1) : undefined}>Trang {formatNumber(data.page + 1)}</Pagination>}
      </>}
  </section>;
}
export function ReportMetricCards({ data, metrics }: { data: ReadReport; metrics: readonly (readonly [string, string])[] }) {
  return <dl className="report-context report-metrics">{metrics.map(([key, title]) => <div key={key}><dt>{title}</dt><dd>{typeof data.summary[key] === "number" ? formatNumber(data.summary[key] as number) : data.summary[key] == null ? "Chưa khả dụng" : String(data.summary[key])}</dd></div>)}</dl>;
}
export function ReportCounts({ values, title, labeler }: { values: ReadReport["summary"][string]; title: string; labeler?: (code: string) => string }) {
  return <div className="report-note" aria-label={title}><strong>{title}: </strong>{typeof values === "object" && values != null && Object.keys(values).length
    ? Object.entries(values).filter(([, value]) => typeof value === "number").map(([key, value]) => `${labeler?.(key) ?? reviewLabels[key] ?? bonusLabels[key] ?? kpiLabels[key] ?? label(displayCode(key))}: ${formatNumber(value as number)}`).join(" · ") : "Chưa có bản ghi"}</div>;
}
export function ReportPagination({ data, turn }: { data: ReadReport; turn: (page: number) => void }) {
  return data.page > 0 || (data.page + 1) * data.size < data.total ? <Pagination label="Phân trang báo cáo" onPrevious={data.page > 0 ? () => turn(data.page - 1) : undefined}
    onNext={(data.page + 1) * data.size < data.total ? () => turn(data.page + 1) : undefined}>Trang {formatNumber(data.page + 1)}</Pagination> : null;
}
function Breakdown({ rows, title }: { rows: ReportItem[]; title: string }) {
  return rows.length ? <TableScroll label={title} className="report-table"><table><caption>{title}</caption><thead><tr><th>Đơn vị</th><th>Hồ sơ</th><th>Đang làm việc</th><th>Còn quan hệ lao động</th></tr></thead>
    <tbody>{rows.map(row => <tr key={String(row.id)}><td>{String(row.name ?? "Chưa có phân công")}</td>{["total", "activeHeadcount", "employedHeadcount"].map(key => <td key={key}>{formatNumber(Number(row[key]))}</td>)}</tr>)}</tbody></table></TableScroll> : null;
}
