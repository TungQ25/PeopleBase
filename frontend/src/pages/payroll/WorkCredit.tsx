import { useState } from "react";
import { Alert, EmptyState, TableScroll } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { Command } from "../attendance/Command";
import { field } from "../attendance/field";
import { post, useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { timestamp } from "../../utils/localDateTime";
import type { Context } from "./model";
import { SourceHistory } from "./SourceHistory";
import {
  canReviewWorkDecision, decisionNumber, sourceMinutes, sourceName, sourceReasons,
  type Block, type WorkDay, type WorkShift,
} from "./sourceReviewModel";

type Work = Block & {
  periodId: number;
  employeeId: number;
  workCreditPolicyId: number;
  workCreditVersion: number;
  standardMinutes: number | null;
  payableMinutes: number | null;
  days: WorkDay[];
};
type Decision = {
  id: number;
  workDate: string;
  slot: string;
  revision: number;
  sourceType: string;
  attendanceVersionId: number;
  attendanceResultId: number;
  acceptedIssueId: number;
  payableMinutes: number;
  evidenceAssetId: number;
  reason: string;
  decidedById: number;
  decidedAt: string;
};

export function WorkCredit({ ctx, employee, path, revision, changed }: {
  ctx: Context; employee: number; path: string; revision: number; changed: () => void;
}) {
  const { can, account } = useAuth();
  const [selected, select] = useState("");
  const [notice, notify] = useState("");
  const [decision, open] = useState<{ day: WorkDay; shift: WorkShift }>();
  const { data: report, state } = useData<Work>(path + "work-credit", revision);
  const verified = report?.periodId === ctx.period.id && report?.employeeId === employee;
  const days = verified ? report.days : [];
  const current = days.find((day) => day.workDate === selected)
    ?? days.find((day) => day.shifts.some((shift) => canReviewWorkDecision(day, shift) && shift.decisionId == null))
    ?? days.find((day) => day.shifts.length > 0) ?? days[0];
  const writable = ctx.period.status === "OPEN" && account?.employeeId !== employee
    && can("payroll.resolve_work_credit", nonSelfScopes);
  const decisionsPath = path + "work-credit-decisions";
  return (
    <section className="pr-periods" aria-label="Quy đổi công theo nhân viên">
      {state}
      {notice && <Alert type="success" onClose={() => notify("")}>{notice}</Alert>}
      {report && !verified && <Alert>Báo cáo không khớp kỳ hoặc nhân viên đang tra cứu.</Alert>}
      {report && verified && <>
        <dl className="pr-period-facts">
          <div><dt>Phút chuẩn toàn kỳ</dt><dd>{sourceMinutes(report.standardMinutes)}</dd></div>
          <div><dt>Phút hưởng dự kiến toàn kỳ</dt><dd>{sourceMinutes(report.payableMinutes)}</dd></div>
          <div><dt>Chính sách quy đổi</dt><dd>#{report.workCreditPolicyId} · Phiên {report.workCreditVersion}</dd></div>
          <div><dt>Kết quả đối soát</dt><dd>{report.blockers.length ? "Còn vướng nguồn" : "Đã kiểm tra"}</dd></div>
        </dl>
        {report.blockers.length > 0 && <Alert type="warning">{sourceReasons(report.blockers)}</Alert>}
        {current ? <>
          <div className="ws-tools">
            <label className="pr-source-filter">Ngày công
              <select value={current.workDate} onChange={(event) => select(event.target.value)}>
                {days.map((day) => <option key={day.workDate} value={day.workDate}>
                  {date(day.workDate)}{day.blockers.length > 0 ? " · Có vướng nguồn" : ""}
                </option>)}
              </select>
            </label>
          </div>
          <dl className="pr-period-facts pr-source-cards">
            <div><dt>Nguồn công theo ngày</dt><dd>{current.attendancePeriodId == null ? "Chưa có nguồn đã chốt"
              : `Kỳ #${current.attendancePeriodId} · Phiên ${current.attendanceVersionNo} (#${current.attendanceVersionId})`}
              {current.sourceType && <small>{sourceName(current.sourceType)}</small>}</dd></div>
            <div><dt>Lịch áp dụng</dt><dd>{current.scheduleId == null ? "—" : "#" + current.scheduleId}
              {current.calendarId != null && <small>Lịch ngày nghỉ #{current.calendarId} · Phiên {current.calendarRevision}</small>}</dd></div>
            <div><dt>Thời lượng theo ngày</dt><dd>{sourceMinutes(current.standardMinutes)} theo lịch
              <small>{sourceMinutes(current.payableMinutes)} hưởng dự kiến</small></dd></div>
          </dl>
          {current.blockers.length > 0 && <Alert type="warning">{sourceReasons(current.blockers)}</Alert>}
          {current.shifts.length > 0 ? <div className="pr-period-table">
            <TableScroll label="Nguồn quy đổi từng ca"><table>
              <thead><tr><th scope="col">Ca / Chấm công</th><th scope="col">Xử lý nguồn</th><th scope="col">Phút theo lịch</th>
                <th scope="col">Phút hưởng dự kiến</th><th scope="col">Quyết định</th></tr></thead>
              <tbody>{current.shifts.map((shift) => <tr key={shift.slot}>
                <th scope="row">{sourceName(shift.slot)}<small>{sourceName(shift.presence)}</small></th>
                <td>{sourceName(shift.reasonCode)}
                  {shift.acceptedIssueId != null && <small>Vấn đề đã chấp nhận #{shift.acceptedIssueId}</small>}
                  {shift.leaveRequestId != null && <small>Đơn nghỉ #{shift.leaveRequestId} · Phiên {shift.leaveRevision ?? "—"}</small>}</td>
                <td>{sourceMinutes(shift.standardMinutes)}</td><td>{sourceMinutes(shift.payableMinutes)}</td>
                <td>{shift.decisionId != null && <small>#{shift.decisionId} · Phiên {shift.lastRevision}</small>}
                  {writable && canReviewWorkDecision(current, shift)
                    ? <button type="button" className="text-button" onClick={() => open({ day: current, shift })}>
                      {shift.decisionId != null ? "Sửa quyết định công" : "Quyết định phút công"}
                    </button> : shift.decisionId == null && "—"}</td>
              </tr>)}</tbody>
            </table></TableScroll>
          </div> : <EmptyState title="Chưa có ca cho ngày này" description="Chọn ngày khác hoặc kiểm tra lịch áp dụng." />}
        </> : <EmptyState title="Chưa có ngày công để đối chiếu" description="Chọn nhân viên khác hoặc kiểm tra nguồn của kỳ." />}
        <Alert type="info">Số phút hưởng là xem trước đầu vào. Quyết định công lưu theo đúng phiên công đã chốt và chứng từ, giữ lịch sử chấm công.</Alert>
        {decision && writable && <Command title={`Quyết định công · #${employee} · ${date(decision.day.workDate)}`}
          close={() => open(undefined)} containerClassName="pr-period-dialog" cancelLabel="Đóng"
          submitLabel="Ghi quyết định công" clearErrorOnEdit
          done={(message) => { notify(message); changed(); }}
          afterReason={<p className="pr-note">Ghi một phiên quyết định mới cho ca. Phiên công đã chốt vẫn được giữ.</p>}
          submit={async (form, _, reason) => {
            const { day, shift } = decision;
            const payableMinutes = decisionNumber(field(form, "minutes"), 0, Math.min(shift.standardMinutes, 1440));
            const evidenceAssetId = decisionNumber(field(form, "asset"), 1, Number.MAX_SAFE_INTEGER);
            const saved = await post<{ id: number; revision: number }>(decisionsPath, {
              workDate: day.workDate, slot: shift.slot, sourceType: day.sourceType,
              attendanceVersionId: day.attendanceVersionId, attendanceResultId: shift.attendanceResultId,
              acceptedIssueId: shift.acceptedIssueId, expectedRevision: shift.lastRevision,
              payableMinutes, evidenceAssetId, reason,
            });
            return `Đã ghi quyết định #${saved.id} · Phiên ${saved.revision} · ${sourceMinutes(payableMinutes)}.`;
          }}>
          <label>Nguồn công đã chốt
            <input readOnly value={`${sourceName(decision.shift.slot)} · Phiên #${decision.day.attendanceVersionId} · Vấn đề #${decision.shift.acceptedIssueId}`} />
          </label>
          <label>Chính sách quy đổi
            <input readOnly value={`#${report.workCreditPolicyId} · Phiên ${report.workCreditVersion}`} />
          </label>
          <div className="pr-period-form-row">
            <label>Phút theo lịch<input readOnly value={decision.shift.standardMinutes} /></label>
            <label>Phút hưởng lương<input name="minutes" type="number" min="0" step="1"
              max={Math.min(decision.shift.standardMinutes, 1440)} required /></label>
          </div>
          <label>ID chứng từ quyết định<input name="asset" type="number" min="1" step="1" max={Number.MAX_SAFE_INTEGER} required /></label>
        </Command>}
      </>}
      <SourceHistory<Decision> path={decisionsPath} title="Lịch sử quyết định công" revision={revision}
        columns={["Ngày / Ca", "Phiên quyết định", "Nguồn đã chốt", "Phút hưởng / Chứng từ", "Lý do / Người ghi"]}>
        {(row) => <tr key={row.id}>
          <th scope="row">{date(row.workDate)}<small>{sourceName(row.slot)}</small></th>
          <td>#{row.id} · Phiên {row.revision}</td>
          <td>{sourceName(row.sourceType)} #{row.attendanceVersionId}
            <small>Kết quả #{row.attendanceResultId} · Vấn đề #{row.acceptedIssueId}</small></td>
          <td>{sourceMinutes(row.payableMinutes)}<small>Chứng từ #{row.evidenceAssetId}</small></td>
          <td>{row.reason}<small>Tài khoản #{row.decidedById} · {timestamp(row.decidedAt)}</small></td>
        </tr>}
      </SourceHistory>
    </section>
  );
}
