import { useState } from "react";
import { useData } from "../my-attendance/data";
import type { Context } from "./model";
import { WorkCredit } from "./WorkCredit";
import { BonusSources, ManualEarnings, OvertimeSources } from "./EarningSources";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { EmployeePicker } from "../schedules/EmployeePicker";
import { date } from "../my-attendance/format";
import { OvertimePayrollSource } from "./OvertimePayrollSource";
import { Alert, EmptyState, TableScroll } from "../../components/Common";
import { readinessChecklist, type Ready } from "./readiness";

const codes: Record<string, string> = {
  MISSING_FINALIZED_ATTENDANCE: "Thiếu công đã chốt",
  DUPLICATE_FINALIZED_ATTENDANCE: "Trùng nguồn công đã chốt",
  MISSING_PLAN_ASSIGNMENT: "Thiếu phân bổ kế hoạch",
  MISSING_EMPLOYMENT_CONTEXT: "Thiếu thông tin hiệu lực làm việc",
  MISSING_PRIMARY_CONTRACT: "Thiếu hợp đồng chính",
  NO_CONFIRMED_EMPLOYEE_DAYS: "Chưa có ngày nhân viên được xác nhận cho kỳ",
  PERIOD_NOT_OPEN: "Kỳ lương chưa ở trạng thái Đang mở",
  SEALED_SNAPSHOT: "Kỳ đang giữ bản chụp đã niêm phong",
  UNVERIFIED_SNAPSHOT_HISTORY: "Lịch sử bản chụp chưa xác minh",
  PAYROLL_RUN_EXISTS: "Kỳ đã có lần tính lương",
  UNVERIFIED_ADJUSTMENT: "Chưa xác minh được nguồn điều chỉnh",
  BLOCKING_PAYROLL_ISSUE: "Có vấn đề lương đang chặn kỳ",
  PAYROLL_CALCULATION_BLOCKING: "Có vấn đề chặn tính lương",
  ASSIGNMENT_MISSING: "Thiếu lịch",
  MISSING_OR_OVERLAP_SALARY: "Thiếu hoặc trùng mức lương",
  INVALID_ALLOWANCE_SOURCE: "Nguồn phụ cấp không hợp lệ",
  MISSING_DEDUCTIONS: "Thiếu bảo hiểm và thuế",
  UNCONFIRMED_DEDUCTIONS: "Khấu trừ chưa xác nhận",
  INVALID_DEDUCTION_SOURCE: "Nguồn khấu trừ không hợp lệ",
  INVALID_WORK_CREDIT_POLICY: "Chưa xác minh được chính sách quy đổi công",
  INVALID_OT_BASIS_POLICY: "Chưa xác minh được căn cứ tăng ca",
  LEAVE_CONFLICT_OR_HISTORY: "Lịch sử nghỉ phép thiếu hoặc có xung đột",
  WORK_CREDIT: "Quy đổi công",
  WORK_CREDIT_DECISION_REQUIRED: "Cần quyết định số phút hưởng lương",
};
const reasons = (items: string[]) =>
  items.map((x) => codes[x] ?? x).join(" · ");
const minutes = (v: number | null) =>
  v == null ? "Chưa xác định" : v + " phút";
const sourceStatus = {
  ready: "Sẵn sàng",
  blocked: "Cần xử lý",
  unchecked: "Chưa xác nhận",
  none: "Không phát sinh nguồn lương",
};

export function Sources({ ctx, overtime, showSnapshots }: {
  ctx: Context;
  overtime?: { employee: number; detail: number };
  showSnapshots: () => void;
}) {
  const [revision, refresh] = useState(0);
  const { data: r, state } = useData<Ready>(ctx.path + "/source-readiness", revision);
  const checklist = r && readinessChecklist(ctx.period.id, r);
  return (
    <>
      <section className="pr-periods" aria-label="Mức sẵn sàng đầu vào">
        <div className="ws-tools">
          <h3>Mức sẵn sàng đầu vào</h3>
          <button type="button" className="text-button" onClick={() => refresh((n) => n + 1)}>Kiểm tra lại nguồn</button>
          <button type="button" className="text-button" onClick={showSnapshots}>Xem bản chụp</button>
          <a href="#payroll-employee-sources" className="text-button">Đối chiếu theo nhân viên</a>
        </div>
        {state}
        {r && !checklist && <Alert>Phạm vi hoặc kỳ của báo cáo không khớp. Hãy kiểm tra lại nguồn.</Alert>}
        {r && checklist && <>
          <dl className="pr-period-cards pr-source-cards">
            <div className="panel"><dt>Nhóm nguồn sẵn sàng</dt><dd>{checklist.readyCount}/{checklist.sources.length}</dd></div>
            <div className="panel"><dt>Nhóm lý do chặn đầu vào</dt><dd>{checklist.blockers.length}</dd></div>
            <div className="panel"><dt>Vấn đề chi trả</dt><dd>—</dd></div>
          </dl>
          <div className="pr-period-table">
            <TableScroll label="Bảng kiểm nguồn đầu vào hiện hành">
              <table>
                <thead><tr><th scope="col">Nguồn</th><th scope="col">Điều kiện kiểm tra</th><th scope="col">Trạng thái</th></tr></thead>
                <tbody>{checklist.sources.map((row) => <tr key={row.name}>
                  <th scope="row">{row.name}</th><td>{row.check}</td>
                  <td>{sourceStatus[row.status]}{row.detail && <small>{row.detail}</small>}</td>
                </tr>)}</tbody>
              </table>
            </TableScroll>
          </div>
          <Alert type="info">Báo cáo kiểm tra nguồn hiện hành cho toàn kỳ ({r.employeeCount} nhân viên).
            Thiếu thông tin ngân hàng hoặc giao dịch thất bại thuộc bước chi trả.</Alert>
          {ctx.period.status === "OPEN" && (checklist.readyToLock
            ? <Alert type="success">Nguồn hiện hành đủ điều kiện để chuyển sang bước khóa đầu vào.</Alert>
            : <Alert type="warning">Chưa đủ điều kiện khóa đầu vào. Kiểm tra nguồn, quyết định công và đầu vào đã xác nhận.</Alert>)}
          {ctx.period.status !== "OPEN" && <Alert type="info">Đối chiếu nguồn đã khóa tại Bản chụp. Báo cáo hiện hành có thể thay đổi.</Alert>}
          {checklist.blockers.length > 0 && <details>
            <summary>Lý do đầu vào bị chặn</summary>
            <ul>{checklist.blockers.map((code) => <li key={code}>{codes[code] ?? code}</li>)}</ul>
          </details>}
          {r.holds.some((code) => code !== "WORK_CREDIT" || !r.workCreditComplete) && <Alert type="warning">
            Tạm giữ: {reasons(r.holds.filter((code) => code !== "WORK_CREDIT" || !r.workCreditComplete))}
          </Alert>}
          <Coverage key={revision} report={r} />
        </>}
      </section>
      <h3 id="payroll-employee-sources">Kiểm tra nguồn theo nhân viên</h3>
      {overtime ? <Individual id={overtime.employee} ctx={ctx} overtimeDetail={overtime.detail} revision={revision}
        sourceChanged={() => refresh((value) => value + 1)} /> : <EmployeePicker>
        {(id) => <Individual key={id} id={id} ctx={ctx} revision={revision}
          sourceChanged={() => refresh((value) => value + 1)} />}
      </EmployeePicker>}
    </>
  );
}

const dayPageSize = 31;

function Coverage({ report }: { report: Ready }) {
  const [employee, choose] = useState("");
  const [page, go] = useState(0);
  const matches = (item: { employeeId: number }) => !employee || String(item.employeeId) === employee;
  const days = report.days.filter(matches);
  const employees = [...new Set([
    ...report.days, ...report.workCreditPreviews, ...report.overtimeSummaries, ...report.kpiBonusSummaries,
  ].map((item) => item.employeeId))].sort((a, b) => a - b);
  return (
    <>
      {!!employees.length && <label className="pr-source-filter">
        Lọc nhân viên trong báo cáo
        <select value={employee} onChange={(event) => { choose(event.target.value); go(0); }}>
          <option value="">Tất cả nhân viên trong kỳ</option>
          {employees.map((id) => <option value={id} key={id}>#{id}</option>)}
        </select>
      </label>}
      <details>
        <summary>Phạm vi công đã chốt theo ngày ({days.length})</summary>
        {days.length > 0 ? <>
          <div className="pr-period-table">
            <TableScroll label="Đối soát nguồn chấm công theo ngày">
              <table>
                <thead><tr><th scope="col">Ngày làm việc</th><th scope="col">Nhân viên</th><th scope="col">Kỳ công / Phiên đã chốt</th><th scope="col">Đối soát</th></tr></thead>
                <tbody>{days.slice(page * dayPageSize, (page + 1) * dayPageSize).map((day) => (
                  <tr key={day.employeeId + "-" + day.workDate}>
                    <th scope="row">{date(day.workDate)}</th>
                    <td>#{day.employeeId}</td>
                    <td>{day.attendancePeriodId == null ? "—" : `#${day.attendancePeriodId} · Phiên ${day.finalizedVersionNo} (#${day.finalizedVersionId})`}</td>
                    <td>{reasons(day.blockers) || (day.finalizedVersionId ? "Có nguồn đã chốt" : "Chưa có tham chiếu ngày")}</td>
                  </tr>
                ))}</tbody>
              </table>
            </TableScroll>
          </div>
          {days.length > dayPageSize && <div className="ws-tools">
            <button type="button" className="text-button" disabled={page === 0} onClick={() => go(page - 1)}>Trang trước</button>
            <span aria-live="polite">Trang {page + 1}/{Math.ceil(days.length / dayPageSize)}</span>
            <button type="button" className="text-button" disabled={(page + 1) * dayPageSize >= days.length}
              onClick={() => go(page + 1)}>Trang sau</button>
          </div>}
        </> : <EmptyState title="Chưa có ngày để đối soát" description="Chọn lại phạm vi nhân viên để xem nguồn công." />}
      </details>
      <details>
        <summary>Quy đổi công dự kiến</summary>
        {report.workCreditPreviews.filter(matches).map((item) => (
          <p key={item.employeeId}>#{item.employeeId} · Chuẩn {minutes(item.standardMinutes)} · Hưởng {minutes(item.payableMinutes)} · {reasons(item.blockers)}</p>
        ))}
        {!report.workCreditPreviews.some(matches) && <p>Chưa có dữ liệu quy đổi công cho phạm vi đang chọn.</p>}
      </details>
      {[{ name: "Tăng ca", rows: report.overtimeSummaries }, { name: "Thưởng KPI", rows: report.kpiBonusSummaries }]
        .map(({ name, rows }) => <details key={name}>
          <summary>{name}</summary>
          {rows.filter(matches).map((row) => <p key={row.employeeId}>
            #{row.employeeId} · Sẵn sàng {row.ready} · Chặn {row.blocked}
            {row.excluded != null && " · Loại " + row.excluded} {reasons(row.blockers)}
          </p>)}
          {!rows.some(matches) && <p>Chưa có nguồn cho phạm vi đang chọn.</p>}
        </details>)}
    </>
  );
}

const individualTabs = ["Quy đổi công", "Nguồn OT", "Thưởng KPI", "Khoản thu nhập"] as const;
type IndividualTab = (typeof individualTabs)[number];

function Individual({ ctx, id, overtimeDetail, revision, sourceChanged }: {
  ctx: Context; id: number; overtimeDetail?: number; revision: number; sourceChanged: () => void;
}) {
  const { can } = useAuth();
  const [tab, set] = useState<IndividualTab>(overtimeDetail == null ? "Quy đổi công" : "Nguồn OT");
  const employeePath = ctx.path + "/employees/" + id + "/";
  const target = { periodId: ctx.period.id, employeeId: id, revision };
  const canViewInputs = can("payroll.view_input", nonSelfScopes);
  return (
    <section className="pr-periods" aria-label={"Đối chiếu nguồn nhân viên #" + id}>
      <nav className="page-tabs" aria-label="Nguồn lương theo nhân viên">
        {individualTabs.filter((name) => name !== "Khoản thu nhập" || canViewInputs).map((name) => (
          <button type="button" key={name} aria-pressed={tab === name} onClick={() => set(name)}>{name}</button>
        ))}
      </nav>
      {tab === "Quy đổi công" && <WorkCredit ctx={ctx} employee={id} path={employeePath} revision={revision}
        changed={sourceChanged} />}
      {tab === "Nguồn OT" && <>
        {overtimeDetail != null && <OvertimePayrollSource detail={overtimeDetail} employee={id} period={ctx.period.id}
          changed={sourceChanged} />}
        <OvertimeSources {...target} path={employeePath + "overtime-sources"} />
      </>}
      {tab === "Thưởng KPI" && <BonusSources {...target} path={employeePath + "kpi-bonus-sources"} />}
      {tab === "Khoản thu nhập" && canViewInputs && <ManualEarnings {...target} path={ctx.path + "/inputs"} />}
    </section>
  );
}
