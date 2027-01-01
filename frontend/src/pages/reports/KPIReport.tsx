import { useState } from "react";
import { useSearchParams } from "react-router-dom";
import { useAuth } from "../../context/AuthContext";
import { hasGrant, nonSelfScopes } from "../../routes/permissions";
import { reviewLabels } from "../kpi-assignment/reviewModel";
import { bonusLabels } from "../kpi-bonus/bonusModel";
import { kpiLabels } from "../kpi-foundation/foundationModel";
import { Alert, EmptyState, Modal, TableScroll } from "../../components/Common";
import { useData } from "../my-attendance/data";
import { label, money } from "../payroll-finance/model";
import { ReportContext, ReportPending } from "./ReportState";
import { ReportCounts, ReportMetricCards, ReportPagination } from "./PeopleReport";
import { kpiReportPath, reportId, reportDecimal, type ReadReport, type ReportItem } from "./peopleReportModel";

const sections = { ASSIGNMENTS: "Phạm vi giao KPI từ nguồn", REVIEWS: "Trạng thái phiên bản Review mới nhất", RESULTS: "Kết quả LOCKED đang có hiệu lực", BONUS: "Trạng thái đề xuất và phê duyệt thưởng" };
const states = { ASSIGNMENTS: ["DRAFT", "ACTIVE", "CANCELLED", "EXEMPT"], REVIEWS: ["DRAFT", "UNDER_MANAGER_REVIEW", "PENDING_APPROVAL", "RETURNED_FOR_REVISION", "APPROVED", "LOCKED", "CANCELLED"], RESULTS: ["LOCKED"], BONUS: ["DRAFT", "PENDING_APPROVAL", "NEEDS_REVISION", "APPROVED", "REJECTED", "CANCELLED"] };
type Section = keyof typeof sections;
export function KPIReportPanel() {
  const { account } = useAuth();const canMoney = hasGrant(account?.grants, "kpi.bonus_view", nonSelfScopes);
  const [params] = useSearchParams();const initial = params.get("kpiCycleId") ?? "";
  const [cycle, editCycle] = useState(initial), [section, choose] = useState<Section>("ASSIGNMENTS"), [status, changeStatus] = useState("");
  const [query, search] = useState<{ cycle: string; section: Section; status: string } | undefined>(reportId(initial) ? { cycle: initial, section: "ASSIGNMENTS", status: "" } : undefined);
  const [page, turn] = useState(0), [revision, reload] = useState(0), [error, fail] = useState("");
  const [cyclePage, turnCycle] = useState(0);
  const cycles = useData<ReadReport>(`/api/reports/kpi/cycles?size=20&page=${cyclePage}`);
  const { data, state, failed, errorStatus } = useData<ReadReport>(query ? kpiReportPath(query.cycle, query.section, query.status, page) : null, revision);
  const [source, inspect] = useState<ReportItem>();
  return <section className="panel ws-panel report-workspace" aria-label="Báo cáo KPI và thưởng">
    <h2>KPI và trạng thái thưởng</h2><p className="report-note">Kết quả chính thức chỉ lấy pointer LOCKED. Tiến độ đã báo cáo không phải actual đã xác minh; thưởng đã duyệt không đồng nghĩa đã ghi nhận lương hoặc chi trả.</p>
    {cycles.data ? <><ReportCounts values={cycles.data.summary.statuses} title="Trạng thái các kỳ được xem" />
      <TableScroll label="Kỳ KPI được phân quyền" className="report-table"><table><thead><tr><th>Kỳ / thời gian</th><th>Trạng thái</th><th>Policy nguồn</th><th>Tra cứu</th></tr></thead><tbody>
        {cycles.data.items.map(item => <tr key={String(item.cycleId)}><td>{String(item.code)}<small>{String(item.startDate)} – {String(item.endDate)}</small></td><td>{kpiLabels[String(item.status)] ?? label(String(item.status))}</td><td>Scoring #{String(item.scoringPolicyId)} · Rating #{String(item.ratingPolicyId)}</td>
          <td><button className="text-button" type="button" onClick={() => { editCycle(String(item.cycleId)); search({ cycle: String(item.cycleId), section, status }); turn(0); }}>Chọn kỳ {String(item.code)}</button></td></tr>)}</tbody></table></TableScroll>
      {!cycles.data.total && <EmptyState title="Chưa có kỳ KPI được xem" description="Không tạo dữ liệu mẫu hoặc kết quả đánh giá giả." />}<ReportPagination data={cycles.data} turn={turnCycle} /></> : <ReportPending source="Danh sách kỳ KPI" failed={cycles.failed} status={cycles.errorStatus} state={cycles.state} />}
    <form className="report-filters report-query" onSubmit={e => { e.preventDefault(); inspect(undefined); turn(0); fail("");
      if (!kpiReportPath(cycle, section, status)) { search(undefined); fail("Nhập ID kỳ KPI hợp lệ."); return; } search({ cycle, section, status }); reload(n => n + 1);
    }}>
      <label>ID kỳ KPI<input name="kpiCycleId" value={cycle} inputMode="numeric" required onChange={e => { editCycle(e.target.value); search(undefined); inspect(undefined); }} /></label>
      <label>Nguồn báo cáo<select value={section} onChange={e => { choose(e.target.value as Section); changeStatus(""); search(undefined); inspect(undefined); }}>{Object.entries(sections).map(([key, name]) => <option key={key} value={key}>{name}</option>)}</select></label>
      <label>Trạng thái<select value={status} onChange={e => { changeStatus(e.target.value); search(undefined); inspect(undefined); }}><option value="">Mọi trạng thái được xem</option>{states[section].map(code => <option key={code} value={code}>{label(code)}</option>)}</select></label>
      <button className="button button-primary">Tra cứu KPI</button>
    </form>
    {error && <Alert>{error}</Alert>}
    {query && !data ? <ReportPending source={sections[query.section]} failed={failed} status={errorStatus} state={state} /> : data && query ? <>
      <ReportContext period={`Kỳ ID ${query.cycle}`} scope="Quyền report + quyền đọc nguồn" source={sections[query.section]} status={`${data.total} bản ghi · ${data.meta.timezone}`} />
      <ReportMetricCards data={data} metrics={query.section === "ASSIGNMENTS" ? [["total", "Assignment nguồn"], ["assignedEmployees", "Người có Assignment được xem"], ["activeAssignedEmployees", "Người có Assignment ACTIVE được xem"]]
        : query.section === "RESULTS" ? [["officialResults", "Kết quả chính thức"], ["unavailableLockedSources", "LOCKED chưa đủ lineage / outcome"]]
        : query.section === "BONUS" ? [["total", "Đề xuất phiên bản mới nhất"], ["approvedAwards", "Award có bản APPROVED hiệu lực"]] : [["total", "Review phiên bản mới nhất"]]} />
      <ReportCounts values={data.summary.statuses} title="Trạng thái nguồn" />
      {query.section === "ASSIGNMENTS" && <Alert type="info">Coverage là số người có Assignment nguồn được xem, không phải tỷ lệ trên toàn bộ nhân sự đủ eligibility. Không suy mẫu số hoặc chuẩn hóa trọng số từ các dòng bị giới hạn phạm vi.</Alert>}
      {query.section === "RESULTS" && <ReportCounts values={data.summary.ratings} title="Phân bố rating của kết quả chính thức" />}
      {query.section === "BONUS" && <Alert type="info">Tổng tiền các Award APPROVED đang hiệu lực trong kỳ: {canMoney && data.summary.approvedAmountState === "AVAILABLE" ? money(String(data.summary.approvedAmount)) : "Bị giới hạn quyền xem tiền"}. Tổng này độc lập bộ lọc trạng thái đề xuất; không xác nhận đã trả tiền.</Alert>}
      {data.items.length ? <TableScroll label="Chi tiết báo cáo KPI" className="report-table"><table><thead><tr><th>Nhân viên / nguồn</th><th>Trạng thái / phiên bản</th><th>{query.section === "RESULTS" ? "Kết quả chính thức" : query.section === "BONUS" ? "Tiền theo nguồn" : "Chính sách / nguồn"}</th><th>Nguồn và phiên bản</th></tr></thead><tbody>
        {data.items.map((item, index) => <tr key={String(item.assignmentId ?? item.reviewVersionId ?? item.proposalId ?? index)}><td>{String(item.employeeName)}<small>{String(item.employeeCode)} · {String(item.code ?? item.reviewId ?? item.awardId ?? "")}</small></td>
          <td>{reviewLabels[String(item.status)] ?? bonusLabels[String(item.status)] ?? kpiLabels[String(item.status)] ?? label(String(item.status))}<small>{item.revisionState === "UNAVAILABLE" ? "Chưa có revision nguồn" : `v${String(item.revision ?? item.version ?? "")}`}</small></td>
          <td>{query.section === "RESULTS" ? item.resultState === "AVAILABLE" ? `${reportDecimal(item.finalScore)} · ${String(item.rating)}` : "Chưa đủ nguồn xác minh"
            : query.section === "BONUS" ? canMoney && item.amountState === "AVAILABLE" ? <>Tính: {money(item.calculatedAmount as string)}<br />Đề xuất: {item.proposedAmount == null ? "Chưa đề xuất" : money(item.proposedAmount as string)}<br />Duyệt: {item.approvedAmount == null ? "Chưa duyệt" : money(item.approvedAmount as string)}</> : "Bị giới hạn quyền xem tiền"
              : item.revisionState === "UNAVAILABLE" ? "Chưa đủ phiên bản nguồn để trả chính sách hoặc trọng số" : <>Chính sách chấm điểm #{String(item.scoringPolicyId)} · Xếp loại #{String(item.ratingPolicyId)}{query.section === "ASSIGNMENTS" && <small>Trọng số nguồn {reportDecimal(item.weight)}%</small>}</>}</td>
          <td><button type="button" className="text-button" onClick={() => inspect(item)}>Xem nguồn và phiên bản</button></td></tr>)}</tbody></table></TableScroll> : <EmptyState title="Không có nguồn phù hợp" description="Không có bản ghi trong kỳ, trạng thái và phạm vi được xem; không tạo kết quả hoặc bằng chứng thay thế." />}
      <ReportPagination data={data} turn={next => { turn(next); inspect(undefined); }} />
    </> : !query && <ReportContext period="Chưa chọn" scope="Theo quyền KPI Report" source="Assignment / Review / LOCKED / Bonus" status="Chưa tra cứu" />}
    {source && data?.items.includes(source) && <Modal title="Nguồn và phiên bản KPI" onClose={() => inspect(undefined)}><div className="report-export-review"><p>Tham chiếu phiên bản, chính sách và quyết định của dữ liệu đang xem.</p><dl className="report-context">
      {Object.entries(source).filter(([key]) => !["calculatedAmount", "proposedAmount", "approvedAmount", "employeeName", "employeeCode"].includes(key)).map(([key, value]) => <div key={key}><dt>{sourceLabel(key)}</dt><dd>{sourceValue(key,value)}</dd></div>)}
    </dl></div></Modal>}
  </section>;
}
function sourceValue(key: string, value: unknown) {
  if (value == null) return "Chưa có";
  if (Array.isArray(value)) return value.map(v => `Giao KPI #${v.assignmentId} r${v.revision} · Đánh giá KPI #${v.assessmentId}`).join("; ");
  if (["finalScore","weight"].includes(key)) return reportDecimal(value);
  if (key === "status") return reviewLabels[String(value)] ?? bonusLabels[String(value)] ?? kpiLabels[String(value)] ?? String(value);
  if (["resultState","revisionState","amountState"].includes(key)) return value === "AVAILABLE" ? "Đủ nguồn / quyền được xác minh" : value === "FORBIDDEN" ? "Bị giới hạn quyền" : "Chưa đủ nguồn xác minh";
  if (key === "outcome") return value === "SCORED" ? "Kết quả chấm điểm" : "Ngoại lệ theo nguồn";
  return String(value);
}
function sourceLabel(key: string) { const labels: Record<string, string> = { assignmentId: "ID giao KPI", reviewId: "ID Review", reviewVersionId: "ID phiên bản Review", version: "Phiên bản", revision: "Revision", employeeId: "ID nhân viên", cycleId: "ID kỳ", status: "Trạng thái", code: "Mã nguồn", definitionId: "ID định nghĩa", effectiveDate: "Ngày hiệu lực", weight: "Trọng số", employeeAssignmentId: "ID phân công nguồn", scoringPolicyId: "ID policy chấm điểm", ratingPolicyId: "ID policy xếp loại", submitDecisionId: "ID quyết định gửi", approvalDecisionId: "ID quyết định duyệt", lockedAt: "Thời điểm khóa", outcome: "Loại kết quả", resultState: "Tình trạng chứng cứ", finalScore: "Điểm cuối", rating: "Xếp loại", resultSources: "Assessment / revision đã pin", proposalId: "ID đề xuất", awardId: "ID Award", bonusPolicyId: "ID policy thưởng", tierId: "ID bậc thưởng", amountState: "Quyền xem tiền", currency: "Tiền tệ" }; return labels[key] ?? key; }
