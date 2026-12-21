import { useState } from "react";
import { Alert, Modal, TableScroll } from "../../components/Common";
import { timestamp } from "../../utils/localDateTime";
import { issueNames } from "../attendance/exceptionData";
import { statuses, units, types as leaveTypes } from "../leave-requests/data";
import { useData } from "../my-attendance/data";
import { attendanceResult, date, label, nextDate, time } from "../my-attendance/format";
import { states, types } from "../overtime/model";
import { EmptyReport, ReportContext, ReportPending } from "./ReportState";
import { reports, type WorkKind } from "./reportModel";
import {
  attendanceCounts, leaveDays, matchesWorkWindow, reportDuration, reportMinutes, reportNumber,
  type AttendanceDay, type AttendanceShift, type LeaveReport, type LeaveSlot,
  type OvertimeAmounts, type OvertimeReport, type OvertimeRequest, type ReportWindow, type WorkRange,
} from "./workReportModel";

export function Work({ kind, employee, from, to, revision }: {
  kind: WorkKind; employee: number; from: string; to: string; revision: number;
}) {
  const context = {
    source: reports[kind].source,
    period: date(from) + " – " + date(to),
    scope: "Nhân viên #" + employee,
  };
  const range = { employeeId: employee, from, to };
  if (kind === "attendance") {
    const exclusive = nextDate(to);
    return <Attendance context={context} expected={{ ...range, to: exclusive }} revision={revision}
      path={"/api/attendance/employees/" + employee + "/results?from=" + from + "&to=" + exclusive} />;
  }
  const path = "/api/reports/employees/" + employee + "/" + kind + "?from=" + from + "&to=" + to;
  return kind === "leave" ? <Absence path={path} context={context} expected={range} revision={revision} />
    : <Overtime path={path} context={context} expected={range} revision={revision} />;
}

type Props = {
  path: string; revision: number; expected: WorkRange;
  context: { source: string; period: string; scope: string };
};

function Metrics({ values }: { values: { label: string; value: string }[] }) {
  return <dl className={"report-context report-metrics" + (values.length === 3 ? " report-metrics-three" : "")}
    aria-label="Chỉ số báo cáo">
    {values.map(metric => <div key={metric.label}><dt>{metric.label}</dt><dd>{metric.value}</dd></div>)}
  </dl>;
}

function Attendance({ path, revision, context, expected }: Props) {
  const { data, failed, errorStatus, state } = useData<ReportWindow & { days: AttendanceDay[] }>(path, revision);
  if (!data) return <ReportPending source={context.source} failed={failed} status={errorStatus} state={state} />;
  if (!matchesWorkWindow(data, expected)) return <Alert>Không xác minh được kỳ hoặc nhân viên của kết quả chấm công.</Alert>;
  const shifts = data.days.flatMap(day => day.calculation?.results ?? []);
  const counts = attendanceCounts(shifts);
  const metric = (value: number) => counts.calculated ? reportNumber(value) : "—";
  const status = !data.days.length ? "Không có kết quả"
    : data.days.some(day => !day.calculation?.results.length) ? "Dữ liệu chưa đầy đủ" : "Kết quả hiện hành";
  return (
    <>
      <ReportContext {...context} status={status} />
      <Metrics values={[
        { label: "Ca có kết quả", value: metric(counts.calculated) },
        { label: "Ca có mặt đủ lượt", value: metric(counts.attended) },
        { label: "Ca thiếu lượt", value: metric(counts.incomplete) },
        { label: "Ca nghỉ được duyệt", value: metric(counts.excused) },
      ]} />
      {!data.days.length ? <EmptyReport /> : (
        <div className="report-table report-attendance-table"><TableScroll label="Kết quả chấm công theo ca">
          <table>
            <thead><tr>
              <th scope="col">Ngày làm việc</th><th scope="col">Ca</th><th scope="col">Yêu cầu</th>
              <th scope="col">Hoàn thành</th><th scope="col">Kết quả</th><th scope="col">Thời lượng làm việc</th>
              <th scope="col">Ngoại lệ ca</th><th scope="col">Phiên nguồn</th>
            </tr></thead>
            {data.days.map(day => <AttendanceRows key={day.workDate} day={day} />)}
          </table>
        </TableScroll></div>
      )}
      <p className="report-note">Nguồn hiện hành ghi nhận lúc {timestamp(data.observedAt)}. Thời lượng trong bảng lấy từ phép tính ca.</p>
    </>
  );
}

function AttendanceRows({ day }: { day: AttendanceDay }) {
  const calculation = day.calculation;
  const results = [...(calculation?.results ?? [])].sort((a, b) =>
    Number(b.slot === "MORNING_SHIFT") - Number(a.slot === "MORNING_SHIFT"));
  const issues = new Map([
    ...(calculation?.issues ?? []).map(issue => [issue.id, issue] as const),
    ...day.openBlockingIssues.map(issue => [issue.id, issue] as const),
  ]);
  const grouped = new Map<string, number>();
  for (const issue of issues.values()) {
    const resolved = issue.state === "RESOLVED" || calculation?.resolvedIssueIds.includes(issue.id);
    const state = resolved ? "Đã xử lý" : issue.blocking ? "Đang chặn" : "Ngoại lệ";
    const title = state + " trong ngày · " + (issueNames[issue.code] ?? issue.code);
    grouped.set(title, (grouped.get(title) ?? 0) + 1);
  }
  const dayCell = <th scope="rowgroup" rowSpan={Math.max(1, results.length)}>
    {date(day.workDate)}
    {[...grouped].map(([title, count]) => <small key={title}>{title}{count > 1 ? " × " + count : ""}</small>)}
  </th>;
  return <tbody>
    {results.length && calculation ? results.map((shift, index) => (
      <tr key={shift.slot}>
        {index === 0 && dayCell}
        <td>{label(shift.slot)}</td><td>{label(shift.requirement)}</td>
        <td>{label(shift.completion)}</td><td>{shift.completion === "INCOMPLETE" ? "—" : attendanceResult(shift.presence)}</td>
        <td>{shift.completion === "INCOMPLETE" ? "—" : reportDuration(shift.normalWorkingSeconds)}</td>
        <td>{shiftIssues(shift)}</td>
        {index === 0 && <td rowSpan={results.length}>#{calculation.id} · v{calculation.revisionNo}
          <small>{calculation.sourceType === "CORRECTED" ? "Hiệu chỉnh" : "Nguồn gốc"} · v{calculation.sourceRevisionNo}</small>
        </td>}
      </tr>
    )) : <tr>{dayCell}<td colSpan={6}>{calculation ? "Chưa có kết quả ca" : label(day.status)}</td><td>—</td></tr>}
  </tbody>;
}

function shiftIssues(shift: AttendanceShift) {
  return [shift.lateViolation ? "Đi muộn" : "", shift.earlyLeaveViolation ? "Về sớm" : ""].filter(Boolean).join(" · ") || "—";
}

const displaySlots = (slots: LeaveSlot[]) =>
  slots.map(slot => date(slot.date) + " · " + (units[slot.unit] ?? slot.unit)).join(", ") || "—";
const days = (value: number | null) => value == null ? "—" : reportNumber(value) + " ngày";

function Absence({ path, revision, context, expected }: Props) {
  const { data, failed, errorStatus, state } = useData<LeaveReport>(path, revision);
  if (!data) return <ReportPending source={context.source} failed={failed} status={errorStatus} state={state} />;
  if (!matchesWorkWindow(data.window, expected)) return <Alert>Không xác minh được kỳ hoặc nhân viên của báo cáo nghỉ phép.</Alert>;
  const approved = data.requests.filter(row => row.status === "APPROVED").length;
  return (
    <>
      <ReportContext {...context} status={data.requests.length ? "Dữ liệu hiện hành" : "Không có kết quả"} />
      <Metrics values={[
        { label: "Đơn trong phạm vi", value: reportNumber(data.requests.length) },
        { label: "Đơn đang ở trạng thái đã duyệt", value: reportNumber(approved) },
        { label: "Nghỉ có hiệu lực", value: days(data.effectiveSlots / 2) },
        { label: "Số dư khả dụng", value: "Chưa có nguồn" },
      ]} />
      {!data.requests.length ? <EmptyReport /> : (
        <div className="report-table"><TableScroll label="Đơn nghỉ theo ngày và ca">
          <table>
            <thead><tr><th scope="col">Đơn nghỉ</th><th scope="col">Loại nghỉ</th>
              <th scope="col">Ngày và ca đề nghị</th><th scope="col">Ngày và ca có hiệu lực</th>
              <th scope="col">Số ngày hiệu lực</th><th scope="col">Trạng thái</th></tr></thead>
            <tbody>{data.requests.map(row => (
              <tr key={row.code}>
                <th scope="row">{row.code}<small>Phiên v{row.version}</small></th>
                <td>{leaveTypes[row.type] ?? row.type}</td><td>{displaySlots(row.requested)}</td>
                <td>{displaySlots(row.effective)}</td><td>{days(leaveDays(row.effective))}</td>
                <td>{statuses[row.status] ?? label(row.status)}</td>
              </tr>
            ))}</tbody>
          </table>
        </TableScroll></div>
      )}
      <p className="report-note">Nguồn đơn và ca có hiệu lực lúc {timestamp(data.window.observedAt)}.
        Số ngày có hiệu lực tính theo ca trong kỳ đã chọn. Số dư khả dụng cần nguồn quỹ phép riêng.</p>
    </>
  );
}

const overtimeMetricNames = {
  requestedSeconds: "Đề nghị", approvedSeconds: "Đã duyệt", confirmedSeconds: "Xác nhận thực tế",
} as const;
const amounts = ["requestedSeconds", "approvedSeconds", "confirmedSeconds"] as const;
const confirmations: Record<string, string> = {
  PENDING_CONFIRMATION: "Chờ xác nhận", OVERDUE_CONFIRMATION: "Quá hạn xác nhận",
  CONFIRMED: "Đã xác nhận", CONFIRMED_NO_OVERTIME: "Xác nhận không tăng ca",
  CONFIRMATION_EXCEPTION: "Có ngoại lệ xác nhận",
};

function Overtime({ path, revision, context, expected }: Props) {
  const { data, failed, errorStatus, state } = useData<OvertimeReport>(path, revision);
  const [selected, choose] = useState<string>();
  if (!data) return <ReportPending source={context.source} failed={failed} status={errorStatus} state={state} />;
  if (!matchesWorkWindow(data.window, expected)) return <Alert>Không xác minh được kỳ hoặc nhân viên của báo cáo tăng ca.</Alert>;
  const request = data.requests.find(row => row.code === selected);
  const status = !data.requests.length ? "Không có kết quả" : data.otherLines ? "Chưa đủ xác nhận" : "Dữ liệu hiện hành";
  return (
    <>
      <ReportContext {...context} status={status} />
      <Metrics values={amounts.map(key => ({ label: overtimeMetricNames[key], value: reportDuration(data[key]) }))} />
      {!data.requests.length ? <EmptyReport /> : <>
        <OvertimeChart data={data} />
        <div className="report-table"><TableScroll label="Đơn tăng ca theo thời lượng">
          <table>
            <thead><tr><th scope="col">Đơn tăng ca</th><th scope="col">Đề nghị (phút)</th><th scope="col">Đã duyệt (phút)</th>
              <th scope="col">Đã xác nhận (phút)</th><th scope="col">Trạng thái đơn</th><th scope="col">Chi tiết</th></tr></thead>
            <tbody>{data.requests.map(row => (
              <tr key={row.code}>
                <th scope="row">{row.code}<small>Phiên v{row.version}</small></th>
                {amounts.map(key => <td key={key}>{reportMinutes(row[key])}</td>)}
                <td>{states[row.status] ?? label(row.status)}</td>
                <td><button type="button" className="text-button" aria-label={"Xem chi tiết tăng ca " + row.code}
                  onClick={() => choose(row.code)}>Xem</button></td>
              </tr>
            ))}</tbody>
          </table>
        </TableScroll></div>
      </>}
      <p className="report-note">Nguồn tăng ca lúc {timestamp(data.window.observedAt)}.
        {data.otherLines > 0 && " Có " + reportNumber(data.otherLines) + " dòng chưa đủ điều kiện cộng thời lượng xác nhận."}</p>
      {request && <OvertimeDetail request={request} close={() => choose(undefined)} />}
    </>
  );
}

function OvertimeChart({ data }: { data: OvertimeAmounts }) {
  const max = Math.max(1, ...amounts.map(key => data[key] ?? 0));
  return <figure className="report-duration-chart">
    <figcaption>Thời lượng tăng ca theo giai đoạn (phút)</figcaption>
    {amounts.map(key => {
      const seconds = data[key];
      return <div key={key}>
        <span>{overtimeMetricNames[key]}</span><strong>{reportMinutes(seconds)}</strong>
        {seconds != null && <meter min={0} max={max} value={seconds} aria-hidden="true" />}
      </div>;
    })}
  </figure>;
}

function OvertimeDetail({ request, close }: { request: OvertimeRequest; close: () => void }) {
  return (
    <Modal title={"Chi tiết tăng ca " + request.code} containerClassName="report-ot-dialog" onClose={close}>
      <div className="report-ot-dialog-body">
        <p>Phiên đơn v{request.version} · {states[request.status] ?? label(request.status)}</p>
        <p>Xác nhận thực tế trong kỳ <strong>{reportDuration(request.confirmedSeconds)}</strong></p>
        <div className="report-table"><TableScroll label="Các khoảng tăng ca trong kỳ">
          <table>
            <thead><tr><th scope="col">Ngày làm việc</th><th scope="col">Xác nhận thực tế</th><th scope="col">Đề nghị</th>
              <th scope="col">Đã duyệt</th><th scope="col">Hình thức bù</th></tr></thead>
            <tbody>{request.details.map((line, index) => (
              <tr key={line.date + ":" + index}>
                <th scope="row">{date(line.date)}</th>
                <td>{line.needsReview ? "Cần đối soát" : reportDuration(line.confirmedSeconds)}
                  {line.status && <small>{confirmations[line.status] ?? label(line.status)}</small>}
                  {line.confirmationVersion != null && <small>Phiên xác nhận v{line.confirmationVersion}</small>}</td>
                <td>{time(line.requestedStart)} – {time(line.requestedEnd)}
                  <small>{reportMinutes(line.requestedSeconds)} phút</small></td>
                <td>{line.approvedSeconds != null ? time(line.approvedStart) + " – " + time(line.approvedEnd) : "—"}
                  {line.approvedSeconds != null && <small>{reportMinutes(line.approvedSeconds)} phút</small>}</td>
                <td>{line.outcome === "PAID" ? "Bù bằng tiền" : line.outcome ? types[line.outcome] ?? "—" : "—"}</td>
              </tr>
            ))}</tbody>
          </table>
        </TableScroll></div>
        <p className="report-note">Hình thức bù là kết quả nghiệp vụ của tăng ca. Số tiền và trạng thái chi trả thuộc dữ liệu lương.</p>
        <button type="button" className="button button-secondary" onClick={close}>Đóng chi tiết</button>
      </div>
    </Modal>
  );
}
