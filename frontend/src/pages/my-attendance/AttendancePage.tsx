import { Requests } from "./Requests";
import { useRef, useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { Alert, EmptyState, PageHeader } from "../../components/Common";
import { readCredential } from "./credential";
import { date, eventTime, label, time } from "./format";
import { message, post, root, useData } from "./data";
import type { Day, Overview, Readiness } from "./types";
import { History } from "./History";
import type { HistoryRow } from "./History";
import { MissingRequest } from "./MissingRequest";
import { Devices } from "./Devices";
import { AttendanceDateFilter, AttendanceSummary, PeriodPicker } from "./AttendanceOverview";
import { displayedPeriod, sameDates, selectPeriod, type OverviewSelection } from "./overview";
import "./attendance.css";

export function AttendancePage() {
  const { account } = useAuth();
  return account?.employeeId ? <Attendance key={JSON.stringify([account.accountId, account.employeeId, account.grants])} /> : null;
}
function Attendance() {
  const { can } = useAuth();
  const [requests, showRequests] = useState(false);
  const [selection, select] = useState<OverviewSelection>();
  const [revision, refresh] = useState(0);
  const [missing, setMissing] = useState<HistoryRow | true | null>(null);
  const [notice, setNotice] = useState("");
  const initial = useData<Overview>(root + "overview", revision);
  const hasOtherRange = !requests && selection && initial.data && !sameDates(selection.dates, initial.data);
  const selected = useData<Overview>(hasOtherRange ? root + "overview?" + new URLSearchParams(selection.dates) : null, revision);
  const overview = hasOtherRange ? selected : initial;
  const data = overview.data;
  const periods = initial.data?.periods ?? [];
  const period = data && displayedPeriod(data, selection);
  const custom = selection?.kind === "custom" ||
    (selection?.kind === "period" && !periods.some(item => item.id === selection.id));
  const missingAllowed = can("attendance.create_missing_request", ["SELF"]);

  function choose(value: string) {
    if (value === "default") {
      select(undefined);
    } else if (value === "custom") {
      const dates = selection?.dates ?? initial.data;
      if (dates) select({ kind: "custom", dates: { from: dates.from, to: dates.to } });
    } else {
      const choice = periods.find(item => String(item.id) === value);
      if (choice) select(selectPeriod(choice));
    }
  }

  function saved(text: string) {
    setNotice(text);
    refresh(n => n + 1);
  }

  const missingButton = missingAllowed && initial.data && (
    <button className="button button-secondary" onClick={() => setMissing(true)}>Đề nghị bổ sung chấm công</button>
  );
  return (
    <div className="page ma">
      <PageHeader title="Chấm công của tôi" description="Xem ca làm việc, lịch sử chấm công và đơn của bạn."
        action={requests ? missingButton : (
          <PeriodPicker periods={periods} current={initial.data && displayedPeriod(initial.data)}
            value={custom ? "custom" : selection?.kind === "period" ? String(selection.id) : "default"}
            disabled={!initial.data} change={choose} />
        )} />
      <nav className="page-tabs page-tabs-filled" aria-label="Chấm công cá nhân">
        <button aria-current={!requests ? "page" : undefined} onClick={() => showRequests(false)}>Tổng quan</button>
        <button aria-current={requests ? "page" : undefined} onClick={() => showRequests(true)}>Đơn của tôi</button>
      </nav>
      {notice && <Alert type="success" onClose={() => setNotice("")}>{notice}</Alert>}
      {requests ? initial.state ?? (initial.data && (
        <Requests today={initial.data.businessDate} revision={revision} saved={saved} />
      )) : (
        <>
          {custom && selection && <AttendanceDateFilter key={selection.dates.from + selection.dates.to}
            dates={selection.dates} apply={dates => select({ kind: "custom", dates })} />}
          {overview.state}
          {data && <AttendanceSummary data={data} period={period} custom={!!custom} />}
          {initial.data && (
            <div className="ma-columns">
              <div className="ma-history-column">
                {data && (
                  <>
                    <History key={data.from + data.to + revision} data={data} period={period}
                      requestMissing={missingAllowed ? setMissing : undefined} />
                    {missingButton && <div>{missingButton}</div>}
                  </>
                )}
              </div>
              <Today day={initial.data.today} timezone={initial.data.timezone} revision={revision} saved={saved} />
            </div>
          )}
        </>
      )}
      {initial.data && missing && (
        <MissingRequest initialDate={missing === true ? initial.data.businessDate : missing.day.workDate}
          initialShiftId={missing === true ? undefined : missing.shift.scheduledShiftId}
          close={() => setMissing(null)} saved={saved} />
      )}
    </div>
  );
}

function Today({ day, timezone, revision, saved }: {
  day: Day;
  timezone: string;
  revision: number;
  saved: (message: string) => void;
}) {
  const { can } = useAuth();
  return (
    <aside className="ma-side" aria-label="Thông tin chấm công hôm nay">
      <section className="panel ma-panel">
        <h2>Chấm công hôm nay</h2><p>{date(day.workDate)} · {timezone}</p>
        {!day.shifts.length && <EmptyState title="Hôm nay chưa có ca làm việc" description="Giờ vào, giờ ra vẫn do máy chủ kiểm tra theo lịch và điều kiện thực tế." />}
        {day.shifts.map(shift => {
          const result = day.attendance?.calculation?.results.find(r => r.slot === shift.slot);
          return <article className="ma-shift" key={shift.slot}><div><strong>{label(shift.slot)}</strong><span>{result ? label(result.completion) : label(day.attendance?.status)}</span></div>
            <p>{time(shift.startTime)} – {time(shift.endTime)}</p><div><span>Vào: {eventTime(result?.effectiveCheckIn)}</span><span>Ra: {eventTime(result?.effectiveCheckOut)}</span></div></article>;
        })}
        {day.contexts.length > 0 && <p>{day.contexts.map(label).join(" · ")}</p>}
        {day.diagnostics.length > 0 && <Alert type="warning">{day.diagnostics.map(label).join(" · ")}</Alert>}
        {can("attendance.self_checkin", ["SELF"]) ? <SelfCheckin revision={revision} saved={saved} /> : <Alert type="info">Bạn chưa có quyền tự chấm công.</Alert>}
      </section>
      <section className="panel ma-panel"><h2>Lịch làm việc của tôi</h2>
        <dl><dt>Lịch được gán</dt><dd>{day.scheduleName ?? "Chưa được gán"}</dd><dt>Hiệu lực từ</dt><dd>{date(day.assignedFrom)}</dd></dl>
        <p>Lịch chỉ đọc. Liên hệ người có thẩm quyền khi cần điều chỉnh.</p>
      </section>
      {can("attendance.view_device", ["SELF"]) && <Devices revision={revision} saved={saved} />}
    </aside>
  );
}
function SelfCheckin({ revision, saved }: { revision: number; saved: (message: string) => void }) {
  const { account } = useAuth();
  const identity = useData<Readiness>(root + "checkin-readiness", revision);
  const credential = readCredential(account!.accountId, account!.employeeId!, identity.data?.activeDeviceId);
  const headers = credential ? { "X-Attendance-Device-Key": credential.key } : undefined;
  const proof = useData<Readiness>(identity.data && credential ? root + `checkin-readiness?deviceId=${credential.deviceId}` : null, revision, headers);
  const readiness = credential ? proof : identity;
  const [busy, setBusy] = useState(false), [notice, setNotice] = useState<{ error: boolean; text: string }>();
  const pending = useRef<{ event: string; key: string } | null>(null), lock = useRef(false);
  async function record(eventType: string) {
    if (!credential || lock.current || !readiness.data?.ready) return;
    lock.current = true; setBusy(true); setNotice(undefined);
    pending.current = pending.current?.event === eventType ? pending.current : { event: eventType, key: crypto.randomUUID() };
    try {
      const receipt = await post<{ status: string; eventAt: string }>(root + "self-logs", { requestKey: pending.current.key, eventType, deviceId: credential.deviceId }, headers);
      pending.current = null;
      saved(`Đã ghi ${label(eventType).toLowerCase()} lúc ${eventTime(receipt.eventAt)}. ${label(receipt.status)}.`);
    } catch (error) { setNotice({ error: true, text: message(error) }); }
    finally { lock.current = false; setBusy(false); }
  }
  return <div className="ma-checkin">
    {identity.state ?? readiness.state}
    {readiness.data?.blockers.map(code => <p className="ma-blocker" key={code}>{label(code)}</p>)}
    <div className="ma-toolbar"><button className="button button-primary" disabled={busy || !readiness.data?.ready} onClick={() => void record("CHECK_IN")}>{busy ? "Đang ghi…" : "Chấm giờ vào"}</button>
      <button className="button button-secondary" disabled={busy || !readiness.data?.ready} onClick={() => void record("CHECK_OUT")}>Chấm giờ ra</button></div>
    {notice && <Alert type={notice.error ? "error" : "success"}>{notice.text}</Alert>}
    <small>Máy chủ ghi thời điểm tiếp nhận và kiểm lại thiết bị, mạng, lịch hiệu lực.</small>
  </div>;
}
