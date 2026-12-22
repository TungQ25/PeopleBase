import { Requests } from "./Requests";
import { useRef, useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { Alert, EmptyState, PageHeader } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { readCredential } from "./credential";
import { date, duration, eventTime, label, nextDate, range, time } from "./format";
import { message, post, root, useData } from "./data";
import type { Overview, Readiness } from "./types";
import { History } from "./History";
import type { HistoryRow } from "./History";
import { MissingRequest } from "./MissingRequest";
import { Devices } from "./Devices";
import "./attendance.css";

export function AttendancePage() {
  const { account } = useAuth();
  return account?.employeeId ? <Attendance key={JSON.stringify([account.accountId, account.employeeId, account.grants])} /> : null;
}
function Attendance() {
  const { can } = useAuth();
  const [requests, showRequests] = useState(false);
  const [selection, select] = useState<{ from: string; to: string }>();
  const [revision, refresh] = useState(0);
  const query = selection ? "?" + new URLSearchParams(selection) : "";
  const overview = useData<Overview>(root + "overview" + query, revision);
  const [rangeError, setRangeError] = useState("");
  const [missing,setMissing] = useState<HistoryRow | true | null>(null);
  const [notice,setNotice] = useState("");
  const data = overview.data;
  return <div className="page ma">
    <PageHeader title="Chấm công của tôi" description="Theo dõi lịch làm việc và ghi nhận giờ vào, giờ ra của bạn." action={data && can("attendance.create_missing_request",["SELF"]) ? <button className="button button-primary" onClick={()=>setMissing(true)}>Đề nghị bổ sung chấm công</button> : undefined}/>
    <nav className="page-tabs page-tabs-filled" aria-label="Chấm công cá nhân"><button aria-current={!requests?"page":undefined} onClick={()=>showRequests(false)}>Tổng quan</button><button aria-current={requests?"page":undefined} onClick={()=>showRequests(true)}>Đơn của tôi</button></nav>
    {notice && <Alert type="success" onClose={()=>setNotice("")}>{notice}</Alert>}
    {overview.state ?? (data && (requests ? <Requests today={data.businessDate} revision={revision} saved={text=>{setNotice(text);refresh(n=>n+1)}}/> : <>
      <div className="ma-toolbar">
        <label>Kỳ công<select aria-label="Kỳ công" value={data.periods.find(p => p.startDate === data.from && nextDate(p.endDate) === data.to)?.id ?? ""}
          onChange={e => { const p = data.periods.find(p => p.id === Number(e.target.value)); if (p) select({ from: p.startDate, to: nextDate(p.endDate) }); }}>
          <option value="">Khoảng ngày tự chọn</option>{data.periods.map(p => <option key={p.id} value={p.id}>{date(p.startDate)} – {date(p.endDate)} · {label(p.state)}</option>)}
        </select></label>
        <form key={data.from + data.to} className="ma-toolbar" onSubmit={e => {
          e.preventDefault(); const f = new FormData(e.currentTarget);
          try { select(range(String(f.get("from")), String(f.get("last")))); setRangeError(""); } catch (error) { setRangeError(message(error)); }
        }}>
          <label>Từ ngày<DateTimeField name="from" defaultValue={data.from} required /></label>
          <label>Đến ngày<DateTimeField name="last" defaultValue={nextDate(data.to, -1)} required /></label>
          <button className="button button-secondary">Xem</button>
        </form>
      </div>
      {!data.periods.length && <Alert type="info">Chưa có kỳ công cho lịch của bạn. Đang xem theo khoảng ngày.</Alert>}
      {rangeError && <Alert>{rangeError}</Alert>}
      <div className="summary-grid">{[
        ["Ca có mặt", data.summary.attendedShifts], ["Thời gian làm việc ghi nhận", duration(data.summary.normalWorkingSeconds)],
        ["Ca đi muộn / về sớm", data.summary.violationShifts], ["Ca thiếu lượt", data.summary.incompleteShifts],
      ].map(([name, value]) => <article key={name}><span>{name}</span><strong>{value ?? "Chưa có dữ liệu"}</strong><small>Trong phần dữ liệu đã tính</small></article>)}</div>
      {data.summary.unavailableDays > 0 && <Alert type="info">Có {data.summary.unavailableDays} ngày chưa có kết quả hiện hành. Tổng hợp chỉ gồm {data.summary.calculatedDays} ngày đã tính; không phải công hưởng lương.</Alert>}
      <div className="ma-columns"><History key={data.from + data.to + revision} data={data} requestMissing={can("attendance.create_missing_request",["SELF"]) ? setMissing : undefined}/><aside className="ma-side"><section className="panel ma-panel">
        <h2>Chấm công hôm nay</h2><p>{date(data.businessDate)} · {data.timezone}</p>
        {!data.today.shifts.length && <EmptyState title="Hôm nay chưa có ca làm việc" description="Giờ vào, giờ ra vẫn do máy chủ kiểm tra theo lịch và điều kiện thực tế." />}
        {data.today.shifts.map(shift => {
          const result = data.today.attendance?.calculation?.results.find(r => r.slot === shift.slot);
          return <article className="ma-shift" key={shift.slot}><div><strong>{label(shift.slot)}</strong><span>{result ? label(result.completion) : label(data.today.attendance?.status)}</span></div>
            <p>{time(shift.startTime)} – {time(shift.endTime)}</p><div><span>Vào: {eventTime(result?.effectiveCheckIn)}</span><span>Ra: {eventTime(result?.effectiveCheckOut)}</span></div></article>;
        })}
        {data.today.contexts.length > 0 && <p>{data.today.contexts.map(label).join(" · ")}</p>}
        {data.today.diagnostics.length > 0 && <Alert type="warning">{data.today.diagnostics.map(label).join(" · ")}</Alert>}
        {can("attendance.self_checkin", ["SELF"]) ? <SelfCheckin revision={revision} saved={text => {setNotice(text);refresh(n => n + 1);}} /> : <Alert type="info">Bạn chưa có quyền tự chấm công.</Alert>}
      </section><section className="panel ma-panel"><h2>Lịch làm việc của tôi</h2>
        <dl><dt>Lịch được gán</dt><dd>{data.today.scheduleName ?? "Chưa được gán"}</dd><dt>Hiệu lực từ</dt><dd>{date(data.today.assignedFrom)}</dd></dl>
        <p>Lịch chỉ đọc. Liên hệ người có thẩm quyền khi cần điều chỉnh.</p>
      </section>{can("attendance.view_device",["SELF"]) && <Devices revision={revision} saved={text=>{setNotice(text);refresh(n=>n+1);}}/>}</aside></div>
    </>))}
      {data && missing && <MissingRequest initialDate={missing===true ? data.businessDate : missing.day.workDate} initialShiftId={missing===true ? undefined : missing.shift.scheduledShiftId} close={()=>setMissing(null)} saved={text=>{setNotice(text);refresh(n=>n+1);}}/>}
  </div>;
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
