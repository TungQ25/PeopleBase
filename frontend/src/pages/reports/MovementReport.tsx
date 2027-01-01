import { useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { Alert, EmptyState, TableScroll } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useData } from "../my-attendance/data";
import { day } from "../payroll-finance/model";
import { ReportContext, ReportPending } from "./ReportState";
import { ReportMetricCards, ReportPagination } from "./PeopleReport";
import { movementReportPath, type ReadReport } from "./peopleReportModel";

const names: Record<string, string> = { JOIN: "Thực nhận việc", DEPARTURE: "Nghỉ việc đã áp dụng", TRANSFER: "Điều chuyển nội bộ", INACTIVE: "Bắt đầu tạm ngừng", RETURN: "Trở lại làm việc" };
export function MovementReportPanel() {
  const [params] = useSearchParams();
  const [query, search] = useState<URLSearchParams | undefined>(() => params.get("report") === "movement" && movementReportPath(params) ? params : undefined);
  const [page, turn] = useState(0), [revision, reload] = useState(0), [error, fail] = useState("");
  const { data, state, failed, errorStatus } = useData<ReadReport>(query ? movementReportPath(query, page) : null, revision);
  return <section className="panel ws-panel report-workspace" aria-label="Báo cáo biến động nhân sự">
    <h2>Biến động nhân sự đã thực hiện</h2><p className="report-note">Kỳ bao gồm cả ngày bắt đầu và ngày kết thúc theo ngày nghiệp vụ của tổ chức. Không dùng ngày tạo hoặc ngày duyệt đơn.</p>
    <form className="report-filters report-query" onSubmit={e => {
      e.preventDefault(); const next = new URLSearchParams(); for (const [key, value] of new FormData(e.currentTarget)) if (typeof value === "string" && value) next.set(key, value);
      if (!movementReportPath(next)) { search(undefined); fail("Chọn khoảng ngày hợp lệ."); return; }
      fail(""); turn(0); search(next); reload(n => n + 1);
    }}>
      <label>Từ ngày<DateTimeField name="from" required defaultValue={query?.get("from") ?? ""} /></label>
      <label>Đến ngày<DateTimeField name="to" required defaultValue={query?.get("to") ?? ""} /></label>
      <label>Sự kiện<select name="kind" defaultValue=""><option value="">Các sự kiện được xem</option>{Object.entries(names).map(([code, name]) => <option key={code} value={code}>{name}</option>)}</select></label>
      <label>Phòng ban tại sự kiện<select name="departmentId" defaultValue=""><option value="">Các đơn vị được xem</option>{(data?.options.departments ?? []).map(d => <option key={String(d.id)} value={String(d.id)}>{String(d.name)}</option>)}</select></label>
      <label>ID nhóm tại sự kiện<input name="teamId" inputMode="numeric" pattern="[1-9][0-9]*" /></label>
      <button className="button button-primary">Tra cứu biến động</button>
    </form>
    {error && <Alert>{error}</Alert>}
    {query && !data ? <ReportPending source="Sự kiện nhận việc và vòng đời đã Apply" failed={failed} status={errorStatus} state={state} /> : data ? <>
      <ReportContext period={`${day(query!.get("from"))} – ${day(query!.get("to"))}`} scope="Cùng quyền trên nguồn và hiện tại" source={`${data.meta.timezone} · nguồn nghiệp vụ duy nhất`} status={`${data.total} sự kiện được xem`} />
      <ReportMetricCards data={data} metrics={[["join", "Thực nhận việc"], ["departure", "Nghỉ việc đã áp dụng"], ["transfer", "Điều chuyển nội bộ"], ["inactive", "Bắt đầu tạm ngừng"], ["return", "Trở lại làm việc"]]} />
      <Alert type="info">Điều chuyển nội bộ không làm tăng hoặc giảm headcount toàn công ty. Không tính tỷ lệ nghỉ việc hoặc headcount đầu/cuối kỳ từ các sự kiện này.</Alert>
      {Number(data.summary.unattributedAtEvent) > 0 && <Alert type="warning">Có sự kiện không có phân công hiệu lực đúng ngày sự kiện. Báo cáo giữ đơn vị chưa khả dụng, không lấy đơn vị hiện tại để gán ngược lịch sử.</Alert>}
      {data.items.length ? <TableScroll label="Chi tiết biến động" className="report-table"><table><thead><tr><th>Sự kiện / ngày nghiệp vụ</th><th>Nhân viên</th><th>Đơn vị tại sự kiện</th><th>Nguồn duy nhất</th><th>Hồ sơ hiện tại</th></tr></thead>
        <tbody>{data.items.map(item => <tr key={String(item.eventKey)}><td>{names[String(item.kind)]}<small>{day(item.eventDate as string)}</small></td><td>{String(item.employeeName)}<small>{String(item.employeeCode)}</small></td>
          <td>{item.kind === "TRANSFER" && <small>Từ {String(item.fromDepartmentName ?? "Chưa khả dụng")} / {String(item.fromTeamName ?? "")}</small>}{String(item.departmentName ?? "Đơn vị chưa khả dụng tại ngày sự kiện")}<small>{String(item.teamName ?? "")}</small></td>
          <td>{String(item.sourceType)} #{String(item.sourceId)}<small>Phiên bản nguồn {String(item.sourceVersion)} · {String(item.eventKey)}</small></td>
          <td><Link to={`/employees/${String(item.employeeId)}`}>Xem hồ sơ được phân quyền</Link></td></tr>)}</tbody></table></TableScroll> : <EmptyState title="Không có sự kiện phù hợp" description="Không có sự kiện thực tế được phép xem trong khoảng ngày đã chọn." />}
      <ReportPagination data={data} turn={turn} />
    </> : <ReportContext period="Chưa chọn kỳ" scope="Theo quyền Employee và Lifecycle" source="Nhận việc / Apply / Return" status="Chưa tra cứu" />}
  </section>;
}
