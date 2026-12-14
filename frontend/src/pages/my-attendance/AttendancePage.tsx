import { Requests } from "./Requests";
import { useRef, useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { Alert, EmptyState, PageHeader } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { readCredential } from "./credential";
import {
  date,
  duration,
  eventTime,
  label,
  nextDate,
  range,
  time,
} from "./format";
import { message, post, root, useData } from "./data";
import type { Overview, Readiness } from "./types";
import { History } from "./History";
import type { HistoryRow } from "./History";
import { MissingRequest } from "./MissingRequest";
import { Devices } from "./Devices";
import "./attendance.css";

export function AttendancePage() {
  const { account } = useAuth();
  return account?.employeeId ? (
    <Attendance
      key={JSON.stringify([
        account.accountId,
        account.employeeId,
        account.grants,
      ])}
    />
  ) : null;
}
function Attendance() {
  const { can } = useAuth();
  const [requests, showRequests] = useState(false);
  const [selection, select] = useState<{ from: string; to: string }>();
  const [revision, refresh] = useState(0);
  const query = selection ? "?" + new URLSearchParams(selection) : "";
  const overview = useData<Overview>(root + "overview" + query, revision);
  const [rangeError, setRangeError] = useState("");
  const [missing, setMissing] = useState<HistoryRow | true | null>(null);
  const [notice, setNotice] = useState("");
  const data = overview.data;
  const canCheckin = can("attendance.self_checkin", ["SELF"]);
  const checkin = useCheckin(!!data && !requests && canCheckin, revision);
  const blockers = checkin.readiness.data?.blockers;
  const networkIssue = blockers?.find((code) => code.startsWith("NETWORK_"));
  const [custom, setCustom] = useState(false);
  const period = data?.periods.find(
    (p) => p.startDate === data.from && nextDate(p.endDate) === data.to,
  );
  const allowMissing = can("attendance.create_missing_request", ["SELF"]);
  function saved(text: string) {
    setNotice(text);
    refresh((n) => n + 1);
  }
  return (
    <div className="page ma">
      <PageHeader
        title="Chấm công của tôi"
        description="Theo dõi ca làm việc, lượt chấm công và đơn của bạn."
        action={
          data &&
          (requests ? (
            <div className="ma-toolbar">
              {allowMissing && (
                <button
                  className="button button-secondary"
                  onClick={() => setMissing(true)}
                >
                  Bổ sung chấm công
                </button>
              )}
              {can("attendance.view_device", ["SELF"]) &&
                can("attendance.create_device_change", ["SELF"]) && (
                  <Devices compact revision={revision} saved={saved} />
                )}
            </div>
          ) : (
            <div className="ma-period">
              <label>
                <select
                  aria-label="Kỳ công"
                  value={custom ? "custom" : (period?.id ?? "range")}
                  onChange={(e) => {
                    const p = data.periods.find(
                      (p) => p.id === Number(e.target.value),
                    );
                    setRangeError("");
                    setCustom(!p);
                    if (p)
                      select({ from: p.startDate, to: nextDate(p.endDate) });
                  }}
                >
                  {!period && (
                    <option value="range" disabled>
                      {date(data.from)} – {date(nextDate(data.to, -1))}
                    </option>
                  )}
                  {data.periods.map((p) => (
                    <option key={p.id} value={p.id}>
                      {date(p.startDate)} – {date(p.endDate)} · {label(p.state)}
                    </option>
                  ))}
                  <option value="custom">Tùy chọn ngày</option>
                </select>
              </label>
              {custom && (
                <>
                  <form
                    key={data.from + data.to}
                    className="ma-toolbar ma-range"
                    onSubmit={(e) => {
                      e.preventDefault();
                      const f = new FormData(e.currentTarget);
                      try {
                        select(
                          range(String(f.get("from")), String(f.get("last"))),
                        );
                        setRangeError("");
                        setCustom(false);
                      } catch (error) {
                        setRangeError(message(error));
                      }
                    }}
                  >
                    <label>
                      Từ ngày
                      <DateTimeField
                        name="from"
                        defaultValue={data.from}
                        required
                      />
                    </label>
                    <label>
                      Đến ngày
                      <DateTimeField
                        name="last"
                        defaultValue={nextDate(data.to, -1)}
                        required
                      />
                    </label>
                    <button className="button button-secondary">Xem</button>
                  </form>
                  {rangeError && <Alert>{rangeError}</Alert>}
                </>
              )}
            </div>
          ))
        }
      />
      <nav className="ma-tabs" aria-label="Chấm công cá nhân">
        <button
          aria-current={!requests ? "page" : undefined}
          onClick={() => showRequests(false)}
        >
          Tổng quan
        </button>
        <button
          aria-current={requests ? "page" : undefined}
          onClick={() => showRequests(true)}
        >
          Đơn của tôi
        </button>
      </nav>
      {notice && (
        <Alert type="success" onClose={() => setNotice("")}>
          {notice}
        </Alert>
      )}
      {overview.state ??
        (data &&
          (requests ? (
            <Requests
              today={data.businessDate}
              revision={revision}
              saved={saved}
            />
          ) : (
            <>
              <div className="ma-metrics">
                {[
                  ["Ca có mặt", data.summary.attendedShifts],
                  [
                    "Thời gian làm việc ghi nhận",
                    duration(data.summary.normalWorkingSeconds),
                  ],
                  ["Ca đi muộn / về sớm", data.summary.violationShifts],
                  ["Ca thiếu lượt", data.summary.incompleteShifts],
                ].map(([name, value]) => (
                  <article className="panel" key={name}>
                    <span>{name}</span>
                    <strong>{value ?? "Chưa có dữ liệu"}</strong>
                    <small>Trong kỳ đã chọn</small>
                  </article>
                ))}
              </div>
              <div className="ma-columns">
                <History
                  key={data.from + data.to + revision}
                  data={data}
                  periodState={period?.state}
                  requestMissing={allowMissing ? setMissing : undefined}
                />
                <aside className="ma-side">
                  <section className="panel ma-panel">
                    <h2>Chấm công hôm nay</h2>
                    <p>
                      {date(data.businessDate)} · {data.timezone}
                    </p>
                    {!data.today.shifts.length && (
                      <EmptyState
                        title="Hôm nay chưa có ca làm việc"
                        description="Giờ vào, giờ ra vẫn do máy chủ kiểm tra theo lịch và điều kiện thực tế."
                      />
                    )}
                    {data.today.shifts.map((shift) => {
                      const result =
                        data.today.attendance?.calculation?.results.find(
                          (r) => r.slot === shift.slot,
                        );
                      return (
                        <article className="ma-shift" key={shift.slot}>
                          <div>
                            <strong>{label(shift.slot)}</strong>
                            <span className="ma-tag">
                              {result
                                ? label(result.completion)
                                : label(data.today.attendance?.status)}
                            </span>
                          </div>
                          <p>
                            {time(shift.startTime)} – {time(shift.endTime)}
                          </p>
                          <div>
                            <span>
                              Vào: {eventTime(result?.effectiveCheckIn)}
                            </span>
                            <span>
                              Ra: {eventTime(result?.effectiveCheckOut)}
                            </span>
                          </div>
                        </article>
                      );
                    })}
                    {data.today.contexts.length > 0 && (
                      <p>{data.today.contexts.map(label).join(" · ")}</p>
                    )}
                    {data.today.diagnostics.length > 0 && (
                      <Alert type="warning">
                        {data.today.diagnostics.map(label).join(" · ")}
                      </Alert>
                    )}
                    {canCheckin ? (
                      <SelfCheckin checkin={checkin} saved={saved} />
                    ) : (
                      <Alert type="info">Bạn chưa có quyền tự chấm công.</Alert>
                    )}
                  </section>
                  <section className="panel ma-panel">
                    <h2>Lịch làm việc của tôi</h2>
                    <dl>
                      <dt>Lịch được gán</dt>
                      <dd>{data.today.scheduleName ?? "Chưa được gán"}</dd>
                      <dt>Hiệu lực từ</dt>
                      <dd>{date(data.today.assignedFrom)}</dd>
                      <dt>Hôm nay</dt>
                      <dd>
                        {data.today.shifts
                          .map((s) => time(s.startTime) + "–" + time(s.endTime))
                          .join(" / ") || "—"}
                      </dd>
                    </dl>
                    <p>
                      Lịch chỉ đọc. Liên hệ người có thẩm quyền khi cần điều
                      chỉnh.
                    </p>
                  </section>
                  {can("attendance.view_device", ["SELF"]) && (
                    <Devices
                      network={
                        canCheckin
                          ? !blockers
                            ? "Chưa xác minh"
                            : networkIssue
                              ? label(networkIssue)
                              : "Đã xác minh"
                          : undefined
                      }
                      revision={revision}
                      saved={saved}
                    />
                  )}
                </aside>
              </div>
            </>
          )))}
      {data && missing && (
        <MissingRequest
          initialDate={
            missing === true ? data.businessDate : missing.day.workDate
          }
          initialShiftId={
            missing === true ? undefined : missing.shift.scheduledShiftId
          }
          close={() => setMissing(null)}
          saved={saved}
        />
      )}
    </div>
  );
}
function useCheckin(enabled: boolean, revision: number) {
  const { account } = useAuth();
  const identity = useData<Readiness>(
    enabled ? root + "checkin-readiness" : null,
    revision,
  );
  const credential = readCredential(
    account!.accountId,
    account!.employeeId!,
    identity.data?.activeDeviceId,
  );
  const headers = credential
    ? { "X-Attendance-Device-Key": credential.key }
    : undefined;
  const proof = useData<Readiness>(
    identity.data && credential
      ? root + `checkin-readiness?deviceId=${credential.deviceId}`
      : null,
    revision,
    headers,
  );
  const readiness = credential ? proof : identity;
  return { identity, credential, readiness, headers };
}
function SelfCheckin({
  checkin,
  saved,
}: {
  checkin: ReturnType<typeof useCheckin>;
  saved: (message: string) => void;
}) {
  const { identity, credential, readiness, headers } = checkin;
  const [busy, setBusy] = useState(false),
    [notice, setNotice] = useState<{ error: boolean; text: string }>();
  const pending = useRef<{ event: string; key: string } | null>(null),
    lock = useRef(false);
  async function record(eventType: string) {
    if (!credential || lock.current || !readiness.data?.ready) return;
    lock.current = true;
    setBusy(true);
    setNotice(undefined);
    pending.current =
      pending.current?.event === eventType
        ? pending.current
        : { event: eventType, key: crypto.randomUUID() };
    try {
      const receipt = await post<{ status: string; eventAt: string }>(
        root + "self-logs",
        {
          requestKey: pending.current.key,
          eventType,
          deviceId: credential.deviceId,
        },
        headers,
      );
      pending.current = null;
      saved(
        `Đã ghi ${label(eventType).toLowerCase()} lúc ${eventTime(receipt.eventAt)}. ${label(receipt.status)}.`,
      );
    } catch (error) {
      setNotice({ error: true, text: message(error) });
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }
  return (
    <div className="ma-checkin">
      {identity.state ?? readiness.state}
      {readiness.data?.blockers.map((code) => (
        <p className="ma-blocker" key={code}>
          {label(code)}
        </p>
      ))}
      <div className="ma-toolbar">
        <button
          className="button button-secondary"
          disabled={busy || !readiness.data?.ready}
          onClick={() => void record("CHECK_IN")}
        >
          {busy ? "Đang ghi…" : "Chấm giờ vào"}
        </button>
        <button
          className="button button-primary"
          disabled={busy || !readiness.data?.ready}
          onClick={() => void record("CHECK_OUT")}
        >
          Chấm giờ ra
        </button>
      </div>
      {notice && (
        <Alert type={notice.error ? "error" : "success"}>{notice.text}</Alert>
      )}
      <small>Máy chủ ghi giờ và kiểm tra thiết bị, mạng, lịch làm việc.</small>
    </div>
  );
}
