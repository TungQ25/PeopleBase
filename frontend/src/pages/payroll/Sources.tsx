import { lockReady } from "./model";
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
type Block = { blockers: string[] };
type Day = Block & {
  employeeId: number;
  workDate: string;
  attendancePeriodId: number | null;
  finalizedVersionNo: number | null;
};
type Summary = Block & {
  employeeId: number;
  ready: number;
  blocked: number;
  excluded?: number;
};
export type Ready = Block & {
  employeeCount: number;
  coveredDays: number;
  requiredDays: number;
  attendanceComplete: boolean;
  compensationCoveredDays: number;
  compensationComplete: boolean;
  inputRequiredEmployees: number;
  inputCoveredEmployees: number;
  inputComplete: boolean;
  checkedSourcesReady: boolean;
  inputLockReady: boolean;
  holds: string[];
  days: Day[];
  workCreditComplete: boolean;
  workCreditPreviews: (Block & {
    employeeId: number;
    standardMinutes: number | null;
    payableMinutes: number | null;
  })[];
  overtimeComplete: boolean;
  overtimeSummaries: Summary[];
  kpiBonusComplete: boolean;
  kpiBonusSummaries: Summary[];
};
const codes: Record<string, string> = {
  MISSING_FINALIZED_ATTENDANCE: "Thiếu công đã chốt",
  MISSING_PLAN_ASSIGNMENT: "Thiếu phân bổ kế hoạch",
  MISSING_PRIMARY_CONTRACT: "Thiếu hợp đồng chính",
  PAYROLL_CALCULATION_BLOCKING: "Có vấn đề chặn tính lương",
  ASSIGNMENT_MISSING: "Thiếu lịch",
  MISSING_OR_OVERLAP_SALARY: "Thiếu hoặc trùng mức lương",
  MISSING_DEDUCTIONS: "Thiếu bảo hiểm và thuế",
  UNCONFIRMED_DEDUCTIONS: "Khấu trừ chưa xác nhận",
  WORK_CREDIT: "Quy đổi công",
  WORK_CREDIT_DECISION_REQUIRED: "Cần quyết định số phút hưởng lương",
};
const reasons = (items: string[]) =>
  items.map((x) => codes[x] ?? x).join(" · ");
const minutes = (v: number | null) =>
  v == null ? "Chưa xác định" : v + " phút";
export function Sources({ ctx, overtime }: { ctx: Context; overtime?: { employee: number; detail: number } }) {
  const [revision, refresh] = useState(0);
  const { data: r, state } = useData<Ready>(ctx.path + "/source-readiness",revision);
  const [employee, choose] = useState("");
  const days =
    r?.days.filter((d) => !employee || String(d.employeeId) === employee) ?? [];
  return (
    <>
      {state}
      {r && (
        <>
          <h3>
            {lockReady(r)
              ? "Nguồn đủ điều kiện khóa"
              : "Chưa đủ điều kiện khóa"}{" "}
            · {r.employeeCount} nhân viên
          </h3>
          <div className="summary-grid">
            {[
              ["Công đã chốt", r.coveredDays + "/" + r.requiredDays],
              [
                "Mức hưởng theo ngày",
                r.compensationCoveredDays + "/" + r.requiredDays,
              ],
              [
                "Đầu vào nhân viên",
                r.inputCoveredEmployees + "/" + r.inputRequiredEmployees,
              ],
              ["Quy đổi công", r.workCreditComplete ? "Đủ" : "Thiếu"],
              ["Tăng ca", r.overtimeComplete ? "Đủ" : "Thiếu"],
              ["Thưởng KPI", r.kpiBonusComplete ? "Đủ" : "Thiếu"],
            ].map(([name, value]) => (
              <div key={name}>
                {name}
                <strong>{value}</strong>
              </div>
            ))}
          </div>
          {!!r.blockers.length && <p>Đang chặn · {reasons(r.blockers)}</p>}
          {!!r.holds.length && <p>Tạm giữ · {reasons(r.holds)}</p>}
          <label>
            Lọc bảng nguồn
            <select value={employee} onChange={(e) => choose(e.target.value)}>
              <option value="">Tất cả nhân viên</option>
              {[
                ...new Set(
                  [
                    ...r.days,
                    ...r.workCreditPreviews,
                    ...r.overtimeSummaries,
                    ...r.kpiBonusSummaries,
                  ].map((d) => d.employeeId),
                ),
              ].map((id) => (
                <option value={id} key={id}>
                  #{id}
                </option>
              ))}
            </select>
          </label>
          <details>
            <summary>Đối soát từng ngày ({days.length})</summary>
            {days.map((d) => (
              <p key={d.employeeId + "-" + d.workDate}>
                #{d.employeeId} · {date(d.workDate)} · Kỳ công{" "}
                {d.attendancePeriodId ?? "—"} · Phiên{" "}
                {d.finalizedVersionNo ?? "—"} ·{" "}
                {reasons(d.blockers) || "Không có cảnh báo"}
              </p>
            ))}
          </details>
          <details>
            <summary>Quy đổi công dự kiến</summary>
            {r.workCreditPreviews
              .filter((d) => !employee || String(d.employeeId) === employee)
              .map((d) => (
                <p key={d.employeeId}>
                  #{d.employeeId} · Chuẩn {minutes(d.standardMinutes)} · Hưởng{" "}
                  {minutes(d.payableMinutes)} · {reasons(d.blockers)}
                </p>
              ))}
          </details>
          {[r.overtimeSummaries, r.kpiBonusSummaries].map((rows, i) => (
            <details key={i}>
              <summary>
                {i ? "KPI" : "OT"} · {rows.length} nhân viên
              </summary>
              {rows
                .filter((d) => !employee || String(d.employeeId) === employee)
                .map((d) => (
                  <p key={d.employeeId}>
                    #{d.employeeId} · Sẵn sàng {d.ready} · Chặn {d.blocked}{" "}
                    {d.excluded != null && " · Loại " + d.excluded}{" "}
                    {reasons(d.blockers)}
                  </p>
                ))}
            </details>
          ))}
        </>
      )}
      <h3>Kiểm tra nguồn theo nhân viên</h3>
      {overtime ? <Individual id={overtime.employee} ctx={ctx} overtimeDetail={overtime.detail} revision={revision}
        sourceChanged={() => refresh((value) => value+1)} /> : <EmployeePicker>
        {(id) => <Individual key={id} id={id} ctx={ctx} />}
      </EmployeePicker>}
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
  const w = useData<Work>(tab === "Công" ? url + "work-credit" : null);
  const ot = useData<OT>(tab === "OT" ? url + "overtime-sources" : null,revision);
  const basis = useData<Basis>(ot.data ? url + "overtime-sources/basis" : null);
  const kpi = useData<KPI>(tab === "KPI" ? url + "kpi-bonus-sources" : null);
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
