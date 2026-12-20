import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { EmployeePicker } from "../schedules/EmployeePicker";
import { date } from "../my-attendance/format";
import { post, useData } from "../my-attendance/data";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { timestamp } from "../../utils/localDateTime";
import { money, type Context } from "./model";
import { OvertimePayrollSource } from "./OvertimePayrollSource";
import { Alert, EmptyState, TableScroll } from "../../components/Common";
import { readinessChecklist, type Ready } from "./readiness";

type Block = { blockers: string[] };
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
      <h3>Kiểm tra nguồn theo nhân viên</h3>
      {overtime ? <Individual id={overtime.employee} ctx={ctx} overtimeDetail={overtime.detail} revision={revision}
        sourceChanged={() => refresh((value) => value + 1)} /> : <EmployeePicker>
        {(id) => <Individual key={id} id={id} ctx={ctx} revision={revision} />}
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
type Shift = {
  slot: string;
  presence: string;
  reasonCode: string;
  standardMinutes: number;
  payableMinutes: number | null;
  attendanceResultId: number | null;
  acceptedIssueId: number | null;
  lastRevision: number | null;
};
type WorkDay = Block & {
  workDate: string;
  attendanceVersionId: number | null;
  sourceType: string;
  shifts: Shift[];
};
type Work = Block & {
  standardMinutes: number | null;
  payableMinutes: number | null;
  days: WorkDay[];
};
type OT = Block & {
  details: (Block & {
    workDate: string;
    detailId: number;
    version: number | null;
    confirmationId: number | null;
    confirmedSeconds: number | null;
    status: string;
    postingStatus: string;
    outcome: string;
  })[];
};
type Basis = Block & {
  componentCodes: string[];
  actualSeconds: number | null;
  earnedAmount: number | null;
  hourlyRate: number | null;
};
type KPI = Block & {
  entries: (Block & {
    proposalId: number;
    version: number;
    status: string;
    timing: string;
  })[];
};
type Amounts = {
  entries: (Block & {
    proposalId: number;
    version: number;
    approvedAmount: number | null;
    previewVnd: number | null;
  })[];
};
function Individual({ ctx, id, overtimeDetail, revision, sourceChanged }: {
  ctx: Context; id: number; overtimeDetail?: number; revision?: number; sourceChanged?: () => void;
}) {
  const { can, account } = useAuth();
  const [tab, set] = useState(overtimeDetail == null ? "Công" : "OT"),
    [target, select] = useState<{ d: WorkDay; s: Shift }>();
  const url = ctx.path + "/employees/" + id + "/";
  const w = useData<Work>(tab === "Công" ? url + "work-credit" : null, revision);
  const ot = useData<OT>(tab === "OT" ? url + "overtime-sources" : null,revision);
  const basis = useData<Basis>(ot.data ? url + "overtime-sources/basis" : null);
  const kpi = useData<KPI>(tab === "KPI" ? url + "kpi-bonus-sources" : null, revision);
  const amounts = useData<Amounts>(
    kpi.data ? url + "kpi-bonus-sources/amounts" : null,
  );
  return (
    <>
      <div className="ws-tools">
        {["Công", "OT", "KPI"].map((k) => (
          <button
            className={
              "button " + (tab === k ? "button-primary" : "button-secondary")
            }
            key={k}
            onClick={() => set(k)}
          >
            {k}
          </button>
        ))}
      </div>
      {tab === "OT" && overtimeDetail != null && <OvertimePayrollSource detail={overtimeDetail}
        employee={id} period={ctx.period.id} changed={sourceChanged} />}
      {w.state}
      {w.data && (
        <>
          <p>
            Chuẩn {minutes(w.data.standardMinutes)} · Hưởng{" "}
            {minutes(w.data.payableMinutes)} · {reasons(w.data.blockers)}
          </p>
          {w.data.days.map((d) => (
            <details key={d.workDate}>
              <summary>
                {date(d.workDate)} · {reasons(d.blockers) || "Chi tiết ca"}
              </summary>
              {d.shifts.map((s) => (
                <p key={s.slot}>
                  {s.slot === "MORNING_SHIFT" ? "Sáng" : "Chiều"} ·{" "}
                  {s.reasonCode} · {minutes(s.payableMinutes)} /{" "}
                  {minutes(s.standardMinutes)}
                  {ctx.period.status === "OPEN" &&
                    account?.employeeId !== id &&
                    can("payroll.resolve_work_credit", nonSelfScopes) &&
                    s.presence === "INCOMPLETE" &&
                    s.acceptedIssueId &&
                    s.attendanceResultId &&
                    d.attendanceVersionId &&
                    s.lastRevision != null &&
                    d.blockers.every(
                      (c) => c === "WORK_CREDIT_DECISION_REQUIRED",
                    ) && (
                      <button
                        className="text-button"
                        onClick={() => select({ d, s })}
                      >
                        Quyết định phút công
                      </button>
                    )}
                </p>
              ))}
            </details>
          ))}
        </>
      )}
      {target && (
        <Command
          title={"Quyết định công · #" + id + " · " + date(target.d.workDate)}
          close={() => select(undefined)}
          done={ctx.done}
          submit={async (f, _, reason) => {
            const { d, s } = target;
            await post(url + "work-credit-decisions", {
              workDate: d.workDate,
              slot: s.slot,
              sourceType: d.sourceType,
              attendanceVersionId: d.attendanceVersionId,
              attendanceResultId: s.attendanceResultId,
              acceptedIssueId: s.acceptedIssueId,
              expectedRevision: s.lastRevision,
              payableMinutes: Number(field(f, "minutes")),
              evidenceAssetId: Number(field(f, "asset")),
              reason,
            });
            return "Đã ghi quyết định công. Kiểm tra lại nguồn.";
          }}
        >
          <p>
            {target.s.slot} · Vấn đề #{target.s.acceptedIssueId}
          </p>
          <label>
            Phút hưởng
            <input
              type="number"
              name="minutes"
              min="0"
              max={target.s.standardMinutes}
              required
            />
          </label>
          <label>
            ID quyết định
            <input type="number" name="asset" min="1" required />
          </label>
        </Command>
      )}
      {ot.state}
      {ot.data && (
        <>
          <p>
            {ot.data.details.length} chi tiết OT · {reasons(ot.data.blockers)}
          </p>
          {ot.data.details.map((x) => (
            <p key={x.detailId}>
              {date(x.workDate)} · #{x.detailId} · Phiên {x.version ?? "—"} ·{" "}
              {x.confirmedSeconds ?? "—"} giây · {x.outcome} {x.status}{" "}
              {x.postingStatus} {reasons(x.blockers)}
            </p>
          ))}
        </>
      )}
      {basis.state}
      {basis.data && (
        <p>
          Căn cứ {basis.data.componentCodes.join(", ")} ·{" "}
          {basis.data.actualSeconds ?? "—"} giây · Đơn giá giờ{" "}
          {basis.data.hourlyRate ?? "—"} · {reasons(basis.data.blockers)}
        </p>
      )}
      {kpi.state}
      {kpi.data && (
        <>
          <p>
            {kpi.data.entries.length} đề xuất · {reasons(kpi.data.blockers)}
          </p>
          {kpi.data.entries.map((x) => (
            <p key={x.proposalId}>
              #{x.proposalId} · Phiên {x.version} · {x.timing} · {x.status}{" "}
              {reasons(x.blockers)}
            </p>
          ))}
        </>
      )}
      {amounts.state}
      {amounts.data?.entries.map((x) => (
        <p key={x.proposalId}>
          #{x.proposalId} · Đã duyệt {money(x.approvedAmount)} · Dự kiến{" "}
          {money(x.previewVnd)} · {reasons(x.blockers)}
        </p>
      ))}
      <SourceHistory
        key={tab + ":" + (revision ?? 0)}
        path={
          url +
          {
            Công: "work-credit-decisions",
            OT: "overtime-sources/history",
            KPI: "kpi-bonus-sources/history",
          }[tab]
        }
      />
    </>
  );
}
type Revision = {
  id?: number;
  proposalId?: number;
  version?: number;
  revision?: number;
  confirmedAt?: string;
  approvedAt?: string;
  decidedAt?: string;
  reason?: string;
  status?: string;
  payableMinutes?: number;
  claimed?: boolean;
};
function SourceHistory({ path }: { path: string }) {
  const [open, set] = useState(false),
    [before, page] = useState<number>();
  const { state, data } = useData<{
    items: Revision[];
    nextBeforeId: number | null;
  }>(open ? path + (before ? "?beforeId=" + before : "") : null);
  return (
    <>
      <button className="text-button" onClick={() => set(!open)}>
        Lịch sử nguồn
      </button>
      {state}
      {data && (
        <>
          {!data.items.length && <p>Chưa có lịch sử.</p>}
          {data.items.map((x, i) => (
            <p key={i}>
              #{x.id ?? x.proposalId} · Phiên {x.version ?? x.revision} ·{" "}
              {timestamp((x.confirmedAt ?? x.approvedAt ?? x.decidedAt)!)}{" "}
              {x.status} {x.reason}{" "}
              {x.payableMinutes != null && minutes(x.payableMinutes)}{" "}
              {x.claimed && "Đã ghi nhận"}
            </p>
          ))}
          {before && <button onClick={() => page(undefined)}>Trang đầu</button>}
          {data.nextBeforeId && (
            <button onClick={() => page(data.nextBeforeId!)}>Trang sau</button>
          )}
        </>
      )}
    </>
  );
}
