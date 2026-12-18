import { useRef, useState, type ReactNode } from "react";
import { Alert } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { Devices } from "./Devices";
import { checkinEvents, networkStatus, pendingCheckinKeys, readPendingCheckin, storePendingCheckin, unconfirmedCheckin } from "./checkin";
import { readCredential, type DeviceCredential } from "./credential";
import { message, post, root, useData } from "./data";
import { date, eventTime, label, time } from "./format";
import type { CheckinEvent, CheckinReceipt, Day, Readiness } from "./types";

export function TodayAttendance({ day, timezone, revision, receipt, recorded, saved, requestDeviceChange }: {
  day: Day;
  timezone: string;
  revision: number;
  receipt?: CheckinReceipt;
  recorded: (receipt: CheckinReceipt) => void;
  saved: (message: string) => void;
  requestDeviceChange?: () => void;
}) {
  const { account, can } = useAuth();
  const accountId = account!.accountId, employeeId = account!.employeeId!;
  const canCheckin = can("attendance.self_checkin", ["SELF"]);
  const canViewDevice = can("attendance.view_device", ["SELF"]);
  const [attempt, recheck] = useState(0);
  const version = revision + attempt;
  const identity = useData<Readiness>(canCheckin ? root + "checkin-readiness" : null, version);
  const activeId = identity.data?.activeDeviceId;
  const credential = activeId ? readCredential(accountId, employeeId, activeId) : null;
  const proof = useData<Readiness>(credential
    ? root + "checkin-readiness?" + new URLSearchParams({ deviceId: String(credential.deviceId) })
    : null, version, credential ? { "X-Attendance-Device-Key": credential.key } : undefined);
  const readiness = credential ? proof : identity;
  const network = networkStatus(readiness.data);
  const verifiedDeviceId = proof.data && !proof.data.blockers.some(code =>
    code === "NO_ACTIVE_DEVICE" || code === "DEVICE_PROOF_MISSING" || code === "DEVICE_NOT_AUTHORIZED",
  ) ? proof.data.activeDeviceId : undefined;
  const off = day.patternContext === "SUNDAY_OFF" || day.patternContext === "PATTERN_OFF";
  const contextLabels = day.contexts.map(label);
  const todayReceipt = receipt?.workDate === day.workDate ? receipt : undefined;

  return (
    <aside className="ma-side" aria-label="Thông tin chấm công hôm nay">
      <section className="panel ma-panel ma-today" aria-labelledby="ma-today-heading">
        <h2 id="ma-today-heading">Chấm công hôm nay</h2>
        <p className="ma-today-date">{date(day.workDate)} · {timezone}</p>
        {day.shifts.length === 0 && <p className="ma-today-context">
          {off ? label(day.patternContext) : "Hôm nay chưa xác định được ca"}
        </p>}
        {day.shifts.map(shift => {
          const result = day.attendance?.calculation?.results.find(row => row.slot === shift.slot);
          return (
            <article className="ma-shift" key={shift.slot}>
              <div><strong>{label(shift.slot)}</strong>
                <span className="ma-period-state">{label(result?.completion ?? day.attendance?.status)}</span>
              </div>
              <p>{shift.startTime && shift.endTime
                ? `${time(shift.startTime)} – ${time(shift.endTime)}` : "Chưa có giờ ca hiệu lực"}</p>
              <div className="ma-shift-times">
                <span>Vào <strong>{eventTime(result?.effectiveCheckIn, timezone)}</strong></span>
                <span>Ra <strong>{eventTime(result?.effectiveCheckOut, timezone)}</strong></span>
              </div>
              {result?.requirement === "NOT_REQUIRED" && <small>{label(result.requirement)}</small>}
            </article>
          );
        })}
        {contextLabels.length > 0 && <p className="ma-today-context">{contextLabels.join(" · ")}</p>}
        {day.diagnostics.length > 0 && <Alert type="warning">{day.diagnostics.map(label).join(" · ")}</Alert>}
        {canCheckin && (
          <CheckinControls accountId={accountId} employeeId={employeeId} workDate={day.workDate}
            credential={credential} readiness={readiness.data} recorded={recorded} refresh={() => recheck(n => n + 1)}>
            {identity.state ?? readiness.state}
            {!canViewDevice && <p>Mạng công ty · {network}</p>}
          </CheckinControls>
        )}
        {!canCheckin && <p>Bạn chưa có quyền tự chấm công.</p>}
        {todayReceipt && <Alert type="success">
          Đã lưu {label(todayReceipt.eventType).toLowerCase()} lúc {eventTime(todayReceipt.eventAt, timezone)}. {label(todayReceipt.status)}.
        </Alert>}
      </section>
      <section className="panel ma-panel ma-today" aria-label="Lịch làm việc của tôi">
        <h2>Lịch làm việc của tôi</h2>
        <dl className="ma-today-facts">
          <dt>Lịch hiệu lực</dt><dd>{day.scheduleName ?? "Chưa được gán"}</dd>
          {day.sourceCorrectionId ? <><dt>Ngày áp dụng hiệu chỉnh</dt><dd>{date(day.workDate)}</dd></>
            : day.assignedFrom && <><dt>Hiệu lực từ</dt><dd>{date(day.assignedFrom)}</dd></>}
          <dt>Giờ theo lịch hôm nay</dt>
          <dd>{day.shifts.length === 0 ? (off ? "Nghỉ theo lịch" : "Chưa xác định") : day.shifts.map(shift => (
            <div key={shift.slot}>{label(shift.slot)} · {shift.startTime && shift.endTime
              ? `${time(shift.startTime)} – ${time(shift.endTime)}` : "Chưa có giờ hiệu lực"}</div>
          ))}</dd>
        </dl>
      </section>
      {canViewDevice && <Devices revision={version} saved={saved} companyNetwork={network}
        verifiedDeviceId={verifiedDeviceId} requestChange={requestDeviceChange} />}
    </aside>
  );
}

function CheckinControls({ accountId, employeeId, workDate, credential, readiness, recorded, refresh, children }: {
  accountId: number;
  employeeId: number;
  workDate: string;
  credential: DeviceCredential | null;
  readiness?: Readiness;
  recorded: (receipt: CheckinReceipt) => void;
  refresh: () => void;
  children: ReactNode;
}) {
  const [pending, setPending] = useState(() => readPendingCheckin(accountId, employeeId));
  const [busy, setBusy] = useState<CheckinEvent>();
  const [error, setError] = useState("");
  const lock = useRef(false);
  const keys = pendingCheckinKeys(pending, workDate, credential?.deviceId);
  const ready = !!credential && readiness?.ready && readiness.activeDeviceId === credential.deviceId;

  async function record(eventType: CheckinEvent) {
    if (!credential || !ready || lock.current) return;
    lock.current = true;
    setBusy(eventType);
    setError("");
    const requestKey = keys[eventType] ?? crypto.randomUUID();
    const current = { workDate, deviceId: credential.deviceId, keys: { ...keys, [eventType]: requestKey } };
    const cleared = { ...current, keys: { ...keys } };
    delete cleared.keys[eventType];
    storePendingCheckin(accountId, employeeId, current);
    setPending(current);
    try {
      const receipt = await post<CheckinReceipt>(root + "self-logs",
        { requestKey, eventType, deviceId: credential.deviceId }, { "X-Attendance-Device-Key": credential.key });
      if (!receipt || !Number.isSafeInteger(receipt.logId) || receipt.eventType !== eventType) {
        throw new Error("Máy chủ chưa trả xác nhận lượt chấm công.");
      }
      storePendingCheckin(accountId, employeeId, cleared);
      setPending(cleared);
      recorded(receipt);
    } catch (failure) {
      if (keys[eventType] || unconfirmedCheckin(failure)) {
        setError(`${message(failure)} Chưa xác nhận lượt ${label(eventType).toLowerCase()}. Gửi lại sẽ dùng cùng mã yêu cầu.`);
      } else {
        storePendingCheckin(accountId, employeeId, cleared);
        setPending(cleared);
        setError(message(failure));
      }
      refresh();
    } finally {
      lock.current = false;
      setBusy(undefined);
    }
  }

  return (
    <div className="ma-checkin">
      {children}
      {readiness && !readiness.ready && <ul className="ma-checkin-blockers">
        {readiness.blockers.map(code => <li key={code}>{label(code)}</li>)}
      </ul>}
      <div className="ma-toolbar">
        {checkinEvents.map(event => <button key={event} type="button"
          className={event === "CHECK_IN" ? "button button-primary" : "button button-secondary"}
          disabled={!!busy || !ready} onClick={() => void record(event)}>
          {busy === event ? "Đang ghi…" : (keys[event] ? "Gửi lại " : "Chấm ") + label(event).toLowerCase()}
        </button>)}
        <button type="button" className="text-button" disabled={!!busy} onClick={refresh}>Kiểm tra lại điều kiện</button>
      </div>
      {error && <Alert>{error}</Alert>}
      <small>Giờ vào và ra hiệu lực hiển thị khi máy chủ đã đối chiếu lượt ghi với ca.</small>
    </div>
  );
}
