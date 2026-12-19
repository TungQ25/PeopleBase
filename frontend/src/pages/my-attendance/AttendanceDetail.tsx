import { useLayoutEffect, useRef, useState } from "react";
import { Alert, Modal, Pagination, TableScroll } from "../../components/Common";
import { timestamp } from "../../utils/localDateTime";
import { attendanceResult, date, duration, eventTime, label, nextDate, time } from "./format";
import { root, useData } from "./data";
import { recordedShiftSeconds, type HistoryRow } from "./historyRows";
import type { Calculation, Period } from "./types";

interface Page<T> { page: number; size: number; total: number; items: T[] }
interface LogVersion {
  revisionId: number | null; eventAt: string; revisionNo: number; reason: string | null;
  voided: boolean; recordedAt: string; timezone: string;
}
interface LogEntry { logId: number; source: string; eventType: string; status: string; effective: LogVersion }
interface LogHistory {
  source: string; eventType: string; excluded: boolean;
  raw: LogVersion; effective: LogVersion; revisions: Page<LogVersion>; relatedWorkDates: string[];
}
interface Version extends Calculation { calculatedAt: string; timezone: string }
interface MissingOptions {
  blockers: string[];
  shifts: { scheduledShiftId: number; events: { available: boolean; reason: string | null }[] }[];
}

export function AttendanceDetail({ row, periods, timezone, employeeId, close, requestMissing }: {
  row: HistoryRow; periods: Period[]; timezone: string; employeeId: number; close: () => void; requestMissing?: () => void;
}) {
  const [logId, selectLog] = useState<number>();
  const opened = useRef<number>(undefined);
  const body = useRef<HTMLDivElement>(null);
  const day = row.day.workDate;
  const path = `/api/attendance/employees/${employeeId}`;
  useLayoutEffect(() => {
    if (logId !== undefined) body.current?.querySelector<HTMLElement>("[data-log-back]")?.focus();
    else if (opened.current !== undefined) {
      body.current?.querySelector<HTMLElement>(`[data-evidence-id="${opened.current}"]`)?.focus();
    }
  }, [logId]);
  return <Modal title={logId === undefined
    ? `Chi tiết chấm công · ${date(day)} · ${label(row.shift.slot)}`
    : `Dấu vết chấm công #${logId}`} onClose={close} containerClassName="ma-attendance-detail">
    <div className="ma-detail-body" ref={body}>
      <div hidden={logId !== undefined}>
        <ShiftDetail row={row} periods={periods} timezone={timezone} path={path}
          openLog={id => { opened.current = id; selectLog(id); }} close={close} requestMissing={requestMissing} />
      </div>
      {logId !== undefined && (
        <LogDetail path={`${path}/logs/${logId}`} back={() => selectLog(undefined)} />
      )}
    </div>
  </Modal>;
}

function ShiftDetail({ row, periods, timezone, path, openLog, close, requestMissing }: {
  row: HistoryRow; periods: Period[]; timezone: string; path: string;
  openLog: (id: number) => void; close: () => void; requestMissing?: () => void;
}) {
  const [page, setPage] = useState(0);
  const [showCalculations, setShowCalculations] = useState(false);
  const day = row.day.workDate;
  const shiftId = row.shift.scheduledShiftId;
  const workDate = new URLSearchParams({ workDate: day });
  const dates = { from: day, to: nextDate(day) };
  const logs = useData<{ logs: Page<LogEntry> }>(
    path + "/logs?" + new URLSearchParams({ ...dates, page: String(page), size: "10" }),
  );
  const missing = useData<MissingOptions>(requestMissing && shiftId != null ? root + "missing-options?" + workDate : null);
  const available = missing.data?.shifts.find(shift => shift.scheduledShiftId === shiftId);
  const canRequest = !!available?.events.some(event => event.available) && !missing.data?.blockers.length;
  const missingMessages = missing.data && !canRequest
    ? missing.data.blockers.length > 0 ? missing.data.blockers :
      (available?.events.flatMap(event => event.reason ? [event.reason] : []) ?? [])
    : [];
  const calculation = row.day.attendance?.calculation;
  const result = row.result;
  const zone = calculation?.timezone ?? row.day.attendance?.timezone ?? timezone;
  const relatedPeriods = periods.filter(period => day >= period.startDate && day <= period.endDate);
  return (
    <>
      <dl className="ma-detail">
        <dt>Lịch làm việc</dt><dd>{row.day.scheduleName ?? "Chưa xác định"}</dd>
        <dt>Giờ theo lịch</dt><dd>{time(row.shift.startTime)} – {time(row.shift.endTime)}</dd>
        <dt>Giờ vào / ra hiệu lực</dt><dd>{eventTime(result?.effectiveCheckIn, zone)} / {eventTime(result?.effectiveCheckOut, zone)}</dd>
        <dt>Lượt chấm công</dt><dd>{label(result?.completion ?? row.day.attendance?.status)}</dd>
        <dt>Kết quả</dt><dd>{attendanceResult(result?.presence)}</dd>
        <dt>Yêu cầu chấm công</dt><dd>{label(result?.requirement)}</dd>
        {result?.coveringReason && <><dt>Nguồn miễn chấm công</dt><dd>{label(result.coveringReason)}</dd></>}
        <dt>Kỳ công liên quan</dt><dd>{relatedPeriods.length
          ? relatedPeriods.map(period => <div key={period.id}>{date(period.startDate)} – {date(period.endDate)} · {label(period.state)}</div>)
          : "Chưa có kỳ công"}</dd>
        <dt>Muộn / về sớm</dt>
        <dd>{result?.effectiveCheckIn ? deviation(result.lateSeconds, result.lateViolation) : "—"} / {result?.effectiveCheckOut
          ? deviation(result.earlyLeaveSeconds, result.earlyLeaveViolation) : "—"}</dd>
        <dt>Thời gian ghi nhận</dt><dd>{duration(recordedShiftSeconds(result))}</dd>
        <dt>Nguồn kết quả</dt><dd>{calculation ? calculationLabel(calculation) : "Chưa có phiên hiện hành"}</dd>
      </dl>
      {!!row.day.diagnostics.length && <p>{row.day.diagnostics.map(label).join(" · ")}</p>}
      {!!row.day.attendance?.openBlockingIssues.length && <Alert type="warning">
        Vấn đề đang chặn trong ngày
        <ul>{row.day.attendance.openBlockingIssues.map(issue => <li key={issue.id}>{label(issue.code)}</li>)}</ul>
      </Alert>}
      <h3>Dấu vết chấm công trong ngày</h3>
      <p>Chọn lượt ghi để xem thời điểm gốc và các bản hiệu chỉnh.</p>
      {logs.state ?? (logs.data && (logs.data.logs.total === 0 ? <p>Chưa có lượt chấm công trong ngày.</p> : (
        <>
          <TableScroll label="Dấu vết chấm công trong ngày">
            <table><thead><tr>{["Sự kiện", "Giờ hiệu lực", "Nguồn", "Khớp ca"].map(column =>
              <th key={column} scope="col">{column}</th>)}</tr></thead>
              <tbody>{logs.data.logs.items.map(log => {
                const match = calculation?.matches.find(item =>
                  item.logId === log.logId && item.logRevisionId === log.effective.revisionId);
                const matchText = log.status !== "ACTIVE" ? label(log.status)
                  : match ? [label(match.status), match.slot && label(match.slot)].filter(Boolean).join(" · ")
                  : "Chưa có kết quả khớp";
                return <tr key={log.logId}>
                  <td><button type="button" className="text-button" data-evidence-id={log.logId} onClick={() => openLog(log.logId)}
                    aria-label={`Xem lượt ${label(log.eventType).toLowerCase()} #${log.logId}`}>{label(log.eventType)}</button></td>
                  <td>{timestamp(log.effective.eventAt, log.effective.timezone)}</td>
                  <td>{label(log.source)}</td><td>{matchText}</td>
                </tr>;
              })}</tbody>
            </table>
          </TableScroll>
          <EvidencePager data={logs.data.logs} label="Phân trang dấu vết chấm công" change={setPage} />
        </>
      )))}
      <details className="ma-calculation-history" onToggle={event => setShowCalculations(event.currentTarget.open)}>
        <summary>Lịch sử tính công</summary>
        {showCalculations && <CalculationHistory path={path} dates={dates} />}
      </details>
      {requestMissing && shiftId == null && <p>Chưa có ca đã lưu để yêu cầu bổ sung.</p>}
      {missing.state}
      {[...new Set(missingMessages)].map(text => <p key={text}>{text}</p>)}
      <footer className="ma-toolbar">
        <button type="button" className="button button-secondary" data-cancel onClick={close}>Đóng chi tiết</button>
        {requestMissing && canRequest && <button type="button" className="button button-primary"
          onClick={requestMissing}>Đề nghị bổ sung chấm công</button>}
      </footer>
    </>
  );
}

function deviation(seconds?: number | null, violation?: boolean) {
  return seconds == null ? "—" : `${Math.floor(seconds / 60)} phút${violation ? " (vi phạm)" : ""}`;
}

function calculationLabel(version: Calculation) {
  return `${version.sourceType === "CORRECTED" ? "Hiệu chỉnh" : "Gốc"} · phiên ${version.revisionNo}`;
}

function CalculationHistory({ path, dates }: { path: string; dates: { from: string; to: string } }) {
  const [page, setPage] = useState(0);
  const response = useData<{ calculations: Page<Version> }>(
    path + "/results/history?" + new URLSearchParams({ ...dates, page: String(page), size: "5" }),
  );
  const data = response.data?.calculations;
  return response.state ?? (data && (data.total === 0 ? <p>Chưa có phiên tính công.</p> : (
    <>
      <ul>{data.items.map(version => <li key={version.sourceType + version.id}>
        {calculationLabel(version)} · {timestamp(version.calculatedAt, version.timezone)} · {version.current ? "Hiện hành" : "Lịch sử"}
      </li>)}</ul>
      <EvidencePager data={data} label="Phân trang lịch sử tính công" change={setPage} />
    </>
  )));
}

function LogDetail({ path, back }: { path: string; back: () => void }) {
  const [page, setPage] = useState(0);
  const response = useData<LogHistory>(path + "?" + new URLSearchParams({ page: String(page), size: "10" }));
  const log = response.data;
  return (
    <>
      {response.state ?? (log && <>
        <dl className="ma-detail">
          <dt>Sự kiện / nguồn</dt><dd>{label(log.eventType)} / {label(log.source)}</dd>
          <dt>Thời điểm gốc</dt><dd>{timestamp(log.raw.eventAt, log.raw.timezone)}</dd>
          <dt>Thời điểm hiệu lực</dt><dd>{timestamp(log.effective.eventAt, log.effective.timezone)}</dd>
          <dt>Hiệu lực</dt><dd>{log.excluded ? "Đã loại khỏi tính công" : log.effective.voided ? "Đã hủy hiệu lực" : "Đang được giữ làm bằng chứng"}</dd>
          <dt>Ngày liên quan</dt><dd>{log.relatedWorkDates.map(date).join(", ") || "—"}</dd>
        </dl>
        <h3>Lịch sử hiệu chỉnh</h3>
        {log.revisions.total === 0 ? <p>Chưa có hiệu chỉnh.</p> :
          <ul>{log.revisions.items.map(version => <li key={version.revisionNo}>
            Phiên {version.revisionNo} · {timestamp(version.eventAt, version.timezone)} · {version.voided ? "Hủy hiệu lực" : "Hiệu chỉnh"}
            {version.reason && <p>{version.reason}</p>}
          </li>)}</ul>}
        <EvidencePager data={log.revisions} label="Phân trang lịch sử hiệu chỉnh" change={setPage} />
      </>)}
      <button type="button" className="button button-secondary" data-log-back onClick={back}>Quay lại ca làm việc</button>
    </>
  );
}

function EvidencePager({ data, label: name, change }: { data: Page<unknown>; label: string; change: (page: number) => void }) {
  if (data.total <= data.size) return null;
  const first = data.page * data.size;
  return <Pagination label={name} onPrevious={data.page > 0 ? () => change(data.page - 1) : undefined}
    onNext={first + data.size < data.total ? () => change(data.page + 1) : undefined}>
    {first + 1}–{Math.min(first + data.size, data.total)} / {data.total}
  </Pagination>;
}
