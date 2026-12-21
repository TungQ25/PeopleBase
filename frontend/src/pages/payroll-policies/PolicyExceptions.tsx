import { useState } from "react";
import { Link } from "react-router-dom";
import { Alert, EmptyState, TableScroll } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { canOpenRoute, type RouteWithPermission } from "../../routes/permissions";
import { timestamp } from "../../utils/localDateTime";
import { useData } from "../my-attendance/data";
import { labels, url, type Period } from "../payroll/model";
import { date } from "../my-attendance/format";

type Guide = { label: string; codes: string[]; remedy: string; route?: RouteWithPermission; path?: string };
const guides: Guide[] = [
  { label: "Tình trạng làm việc hoặc hợp đồng", codes: ["MISSING_EMPLOYMENT_CONTEXT", "MISSING_PRIMARY_CONTRACT",
    "CONTRACT_PENDING_EFFECTIVE", "REHIRE_REVIEW", "INACTIVE_POLICY_REVIEW", "NO_CONFIRMED_EMPLOYEE_DAYS"],
    remedy: "Đối chiếu hồ sơ và ngày đủ điều kiện tham gia kỳ.", route: "employees", path: "/employees" },
  { label: "Mức lương hoặc phụ cấp", codes: ["MISSING_OR_OVERLAP_SALARY", "INVALID_ALLOWANCE_SOURCE", "INCOMPLETE_COMPENSATION"],
    remedy: "Đối chiếu quyết định và các đoạn hiệu lực của phân bổ." },
  { label: "Thiếu lịch hoặc lệch phiên", codes: ["ASSIGNMENT_MISSING", "ATTENDANCE_SCHEDULE_MISMATCH", "INVALID_SCHEDULE_PATTERN", "INVALID_SHIFT_MINUTES"],
    remedy: "Đối chiếu phiên lịch và ca áp dụng.", route: "schedules", path: "/work-schedules" },
  { label: "Kết quả công chưa đủ", codes: ["MISSING_FINALIZED_ATTENDANCE", "DUPLICATE_FINALIZED_ATTENDANCE", "DUPLICATE_ATTENDANCE_RESULT",
    "UNRESOLVED_INCOMPLETE", "WORK_CREDIT_DECISION_REQUIRED", "INCOMPLETE_ATTENDANCE", "INCOMPLETE_WORK_CREDIT"],
    remedy: "Đối soát nguồn công, phiên chốt và quyết định quy đổi.", route: "attendance", path: "/attendance" },
  { label: "Nguồn nghỉ xung đột hoặc thiếu lịch sử", codes: ["LEAVE_CONFLICT_OR_HISTORY", "LEAVE_POLICY_REQUIRED", "COMPENSATORY_LEDGER_MISSING"],
    remedy: "Đối chiếu phê duyệt, lịch sử nghỉ và sổ nghỉ bù.", route: "leaveApprovals", path: "/leave-approvals" },
  { label: "Nguồn tăng ca chưa đủ", codes: ["INCOMPLETE_OVERTIME", "OT_PENDING_CONFIRMATION", "OT_STALE_CALCULATION",
    "OT_BLOCKED_SOURCE", "OT_PAID_POSTING_MISSING", "OT_PAID_POSTING_REVERSED", "OT_CLAIM_SOURCE_CHANGED", "OT_ALREADY_CLAIMED"],
    remedy: "Đối chiếu phiên xác nhận thực tế và kết quả bù đắp.", route: "overtime", path: "/overtime" },
  { label: "Đầu vào thuế, bảo hiểm hoặc khoản nhập tay", codes: ["MISSING_DEDUCTIONS", "UNCONFIRMED_DEDUCTIONS",
    "INVALID_DEDUCTION_SOURCE", "INCOMPLETE_PAYROLL_INPUT", "INPUT_OUTSIDE_PAYROLL_POPULATION", "UNCONFIRMED_MANUAL_INPUT", "INVALID_MANUAL_INPUT_SOURCE"],
    remedy: "Đối soát các đầu vào đã lưu và trạng thái xác nhận.", route: "payroll", path: "/payroll" },
  { label: "Nguồn thưởng KPI", codes: ["INCOMPLETE_KPI_BONUS", "INVALID_BONUS_INPUT"],
    remedy: "Đối chiếu khoản thưởng đã duyệt và nguồn được tiếp nhận.", route: "payroll", path: "/payroll" },
  { label: "Mẫu số tính lương hoặc tăng ca", codes: ["PAYROLL_CALCULATION_BLOCKING", "OT_ACTUAL_HOURS_ZERO", "OT_ACTUAL_HOURS_UNRESOLVED"],
    remedy: "Kiểm giờ thường thực tế trong tháng và phút công chuẩn toàn kỳ." },
  { label: "Thiếu chính sách, phân bổ hoặc hệ số", codes: ["INVALID_OT_BASIS_POLICY", "INVALID_WORK_CREDIT_POLICY",
    "OT_POLICY_NOT_EFFECTIVE", "OT_INVALID_MULTIPLIER", "MISSING_PLAN_ASSIGNMENT"],
    remedy: "Đối chiếu quyết định và phiên đang áp dụng của nguồn liên quan." },
];
const guidance = new Map(guides.flatMap((guide) => guide.codes.map((code) => [code, guide] as const)));

type SnapshotHistory = { status: string; firstLockedAt: string | null; historyUnknown: boolean;
  latestVersion: number | null; currentSnapshotId: number | null; items: { snapshotId: number; version: number;
    sealed: boolean; current: boolean; sealedAt: string | null }[] };
type Blockers = { blockers: string[] };
type Readiness = Blockers & { holds: string[]; inputLockReady: boolean; days: Blockers[];
  workCreditPreviews: Blockers[]; overtimeSummaries: Blockers[]; kpiBonusSummaries: Blockers[] };

export function PolicyExceptions() {
  const periods = useData<Period[]>(url);
  const [selected, choose] = useState("");
  const period = periods.data?.find((row) => String(row.id) === selected);
  return <section className="pp-catalog" aria-label="Ngoại lệ chính sách lương">
    <h2>Ngoại lệ và trạng thái khóa kỳ</h2>
    {periods.state}
    {periods.data && <label className="pp-policy-period">Kỳ đối chiếu
      <select value={selected} onChange={(event) => choose(event.target.value)}>
        <option value="">Chọn kỳ lương</option>
        {periods.data.map((row) => <option key={row.id} value={row.id}>{row.displayName || row.code} · {date(row.startDate).slice(3)}</option>)}
      </select>
    </label>}
    {period ? <PeriodExceptions key={period.id} period={period} /> :
      <ExceptionTable rows={guides.map((guide) => ({ guide, label: guide.label, codes: [] }))} />}
    <Alert type="info">Xử lý ngoại lệ tại nguồn nghiệp vụ. Thiếu thông tin ngân hàng ảnh hưởng bước chi trả.</Alert>
  </section>;
}

function PeriodExceptions({ period }: { period: Period }) {
  const snapshots = useData<SnapshotHistory>(url + "/" + period.id + "/snapshots?limit=10");
  const state = snapshots.data;
  const open = state?.status === "OPEN" && state.currentSnapshotId == null && !state.historyUnknown;
  const readiness = useData<Readiness>(open ? url + "/" + period.id + "/source-readiness" : null);
  const report = readiness.data;
  const codes = report ? [...new Set([
    ...report.blockers, ...report.days.flatMap((entry) => entry.blockers), ...report.holds.filter((hold) => hold !== "WORK_CREDIT"),
    ...report.workCreditPreviews.flatMap((entry) => entry.blockers), ...report.overtimeSummaries.flatMap((entry) => entry.blockers),
    ...report.kpiBonusSummaries.flatMap((entry) => entry.blockers),
  ])] : [];
  const grouped = new Map<string, IssueRow>();
  for (const code of codes) {
    const guide = guidance.get(code);
    const label = guide?.label ?? code;
    const group = grouped.get(label);
    if (group) group.codes.push(code);
    else grouped.set(label, { guide, label, codes: [code] });
  }
  return <>
    {snapshots.state}
    {state && <>
      <dl className="panel pp-catalog-facts">
        <div><dt>Trạng thái kỳ</dt><dd>{labels[state.status] ?? state.status}</dd></div>
        <div><dt>Khoảng kỳ</dt><dd>{date(period.startDate)} – {date(period.endDate)}</dd></div>
        <div><dt>Khóa đầu tiên</dt><dd>{state.firstLockedAt ? timestamp(state.firstLockedAt) :
          state.historyUnknown ? "Chưa xác minh" : "Chưa ghi nhận"}</dd></div>
        <div><dt>Bản chụp gần nhất</dt><dd>{state.latestVersion == null ? "Chưa có" : "Phiên " + state.latestVersion}</dd></div>
      </dl>
      {(state.latestVersion != null || !open) && <Alert type="warning">
        {open ? "Kỳ đang mở và vẫn giữ lịch sử bản chụp. Phân bổ giao với kỳ đã có bản chụp được bảo vệ."
          : "Kỳ đã khóa hoặc chưa xác minh được lịch sử nguồn. Tra cứu bản chụp đã lưu trước khi xử lý."}
      </Alert>}
      {!!state.items.length && <div className="panel pp-catalog-table">
        <TableScroll label="Bản chụp nguồn kỳ lương">
          <table><thead><tr><th>Phiên</th><th>Trạng thái</th><th>Thời điểm niêm phong</th></tr></thead>
            <tbody>{state.items.map((row) => <tr key={row.snapshotId}>
              <th scope="row">Phiên {row.version}</th><td>{row.current ? "Bản đang dùng" : "Bản lưu lịch sử"}</td>
              <td>{row.sealed && row.sealedAt ? timestamp(row.sealedAt) : "Chưa xác nhận"}</td>
            </tr>)}</tbody>
          </table>
        </TableScroll>
      </div>}
    </>}
    {readiness.state}
    {report && (codes.length ? <ExceptionTable rows={[...grouped.values()]} /> :
      <EmptyState title="Chưa ghi nhận ngoại lệ từ nguồn đã kiểm tra"
        description={report.inputLockReady ? "Backend xác nhận đủ điều kiện khóa đầu vào." : "Chưa xác nhận đủ điều kiện khóa đầu vào."} />)}
  </>;
}

type IssueRow = { guide?: Guide; label: string; codes: string[] };
function ExceptionTable({ rows }: { rows: IssueRow[] }) {
  const { account } = useAuth();
  return <div className="panel pp-catalog-table pp-exception-table">
    <TableScroll label="Ngoại lệ và hướng đối soát">
      <table>
        <thead><tr><th scope="col">Vấn đề / Bối cảnh</th><th scope="col">Nơi đối soát</th></tr></thead>
        <tbody>{rows.map(({ guide, label, codes }) => <tr key={label}>
          <th scope="row">{label}{!!codes.length && codes[0] !== label && <small>{codes.join(" · ")}</small>}</th>
          <td>{guide?.remedy ?? "Đối chiếu mã phản hồi trong Quản lý bảng lương."}
            {guide?.route && guide.path && canOpenRoute(account?.grants, guide.route) && <small>
              <Link to={guide.path}>Mở nguồn liên quan</Link>
            </small>}
          </td>
        </tr>)}</tbody>
      </table>
    </TableScroll>
  </div>;
}
