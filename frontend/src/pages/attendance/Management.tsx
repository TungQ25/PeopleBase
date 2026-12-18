import "../schedules/schedule.css";
import { useEffect, useRef, useState } from "react";
import { Link } from "react-router-dom";
import { Alert, Modal, PageHeader, Pagination } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import { canOpenRoute, nonSelfScopes } from "../../routes/permissions";
import { EmployeePicker } from "../schedules/EmployeePicker";
import { useData, message } from "../my-attendance/data";
import { date, duration, eventTime, label, nextDate, range } from "../my-attendance/format";
import { timestamp } from "../../utils/localDateTime";
import { Exceptions } from "./Exceptions";
import { Devices } from "./Devices";
import { Missing } from "./Missing";
import { Manual } from "./Manual";
import { DailyAttendance } from "./DailyAttendance";
import { useDailyAttendance } from "./dailyAttendanceData";
import "./management.css";

const tabs = {
  daily: "Chấm công theo ngày",
  exceptions: "Ngoại lệ",
  missing: "Đơn bổ sung",
  devices: "Đơn đổi thiết bị",
};

export function Management() {
  const { account } = useAuth();
  return account && <ManagementWorkspace key={JSON.stringify([account.accountId, account.grants])} />;
}

function ManagementWorkspace() {
  const { account, can } = useAuth();
  const [tab, go] = useState<keyof typeof tabs>("daily");
  const [manual, showManual] = useState(false);
  const [person, selectPerson] = useState<{id: number; name: string; day: string}>();
  const [revision, refresh] = useState(0);
  const [notice, show] = useState("");
  const daily = useDailyAttendance(revision, tab === "daily");
  const canApprove = can("attendance.approve_device_change", nonSelfScopes);
  const canEnter = can("attendance.manual_entry", nonSelfScopes);
  const dailyTab = tab === "daily";
  const workDate = daily.data?.workDate ?? daily.filters.workDate;
  const done = (text: string) => {show(text); refresh(n => n + 1);};

  function changeTab(target: keyof typeof tabs) {
    go(target);
    showManual(false);
    selectPerson(undefined);
    show("");
  }

  return (
    <div className="page am">
      <PageHeader title="Quản lý chấm công" description="Theo dõi ca làm việc, kết quả chấm công và ngoại lệ."
        action={dailyTab && canEnter && (
          <button className="button button-secondary" aria-expanded={manual} onClick={() => showManual(v => !v)}>
            {manual ? "Đóng nhập thủ công" : "+ Nhập thủ công"}
          </button>
        )} />
      {notice && <Alert type="success" onClose={() => show("")}>{notice}</Alert>}
      {dailyTab && <DailySummary data={daily.data} tableFiltered={!!(daily.filters.slot || daily.filters.completion ||
        daily.filters.presence || daily.filters.issue)} />}
      <nav className="page-tabs" aria-label="Quản lý chấm công">
        {Object.entries(tabs).filter(([key]) => key !== "devices" || canApprove).map(([key, title]) => (
          <button key={key} aria-current={key === tab ? "page" : undefined} onClick={() => changeTab(key as keyof typeof tabs)}>
            {title}
          </button>
        ))}
      </nav>
      {dailyTab && manual && (
        <EmployeePicker>{id => <EmployeeWorkspace id={id} day={workDate} mode="manual" updated={() => refresh(n => n + 1)} />}</EmployeePicker>
      )}
      {dailyTab ? (
        <>
          <DailyAttendance {...daily} open={(employee, day) => selectPerson({id: employee.id, name: employee.name, day})} />
          <div className="am-navigation">
            {canOpenRoute(account?.grants, "schedules") && <Link className="button button-secondary" to="/work-schedules">Lịch làm việc và chốt công</Link>}
            <button className="button button-secondary" onClick={() => changeTab("exceptions")}>Xem ngoại lệ</button>
          </div>
        </>
      ) : tab === "devices" && canApprove ? (
        <Devices />
      ) : tab === "exceptions" || tab === "missing" ? (
        <EmployeePicker>{id => <EmployeeWorkspace id={id} day={workDate} mode={tab} />}</EmployeePicker>
      ) : null}
      {person && <EmployeeDay key={person.id + person.day} {...person} revision={revision} done={done}
        close={() => selectPerson(undefined)} />}
    </div>
  );
}

function DailySummary({data, tableFiltered}: {data: ReturnType<typeof useDailyAttendance>["data"]; tableFiltered: boolean}) {
  const summary = data?.summary;
  const metrics = [
    ["Ca theo lịch", summary?.scheduledShifts], ["Có mặt", summary?.attended], ["Thiếu lượt", summary?.incomplete],
    ["Nghỉ được duyệt", summary?.excusedLeave], ["Ngoại lệ chặn", summary?.blockingIssues],
  ] as const;
  return (
    <>
      <div className="summary-grid am-summary" aria-label="Thống kê chấm công">
        {metrics.map(([name, value]) => <div key={name}>{name}<strong>{value ?? "—"}</strong></div>)}
      </div>
      {summary && (
        <>
          {summary.calculatedShifts < summary.scheduledShifts && (
            <p className="am-coverage">Có kết quả cho {summary.calculatedShifts}/{summary.scheduledShifts} ca theo lịch.</p>
          )}
          {tableFiltered && <p className="am-coverage">Thống kê theo ngày công, phòng ban và nhân viên tìm được.</p>}
          {summary.blockingIssues > 0 && (
            <Alert type="warning">{summary.blockingIssues} ngoại lệ chặn trong phạm vi đang xem. Cần xử lý trước khi chốt kỳ.</Alert>
          )}
        </>
      )}
    </>
  );
}

type Shift = {
  slot: string;
  completion: string;
  presence: string;
  requirement: string;
  effectiveCheckIn: string | null;
  effectiveCheckOut: string | null;
  normalWorkingSeconds: number | null;
  lateSeconds: number;
  earlyLeaveSeconds: number;
  lateViolation: boolean;
  earlyLeaveViolation: boolean;
};
function outcome(s: Shift) {
  return [...new Set([label(s.completion), label(s.presence)])].join(" · ");
}
type Day = {
  workDate: string;
  status: string;
  openBlockingIssues: { id: number; code: string }[];
  calculation: {
    results: Shift[];
    reason: string;
    revisionNo: number;
    calculatedAt: string;
    scheduleId: number;
    matches: { logId: number; eventAt: string; status: string; slot: string }[];
  } | null;
};
export type Version = {
  eventAt: string;
  reason: string;
  revisionNo: number;
  voided: boolean;
  recordedAt: string;
  actorId: number;
};
export type Log = {
  workDate: string;
  logId: number;
  source: string;
  eventType: string;
  effective: Version;
};
export type Page<T> = { items: T[]; total: number; page: number; size: number };
export type Context = {
  id: number;
  base: string;
  period: string;
  revision: number;
  done: (s: string) => void;
};
export function Pager({
  data,
  page,
  change,
}: {
  data: Page<unknown>;
  page: number;
  change: (p: number) => void;
}) {
  return (
    <Pagination
      label="Phân trang quản lý chấm công"
      onPrevious={page > 0 ? () => change(page - 1) : undefined}
      onNext={(page + 1) * data.size < data.total ? () => change(page + 1) : undefined}
    >
      {data.total} mục · Trang {page + 1}
    </Pagination>
  );
}
function EmployeeWorkspace({ id, day, mode, updated }: {
  id: number; day: string; mode: "manual" | "exceptions" | "missing"; updated?: () => void;
}) {
  const today = day || new Intl.DateTimeFormat("sv-SE", {timeZone: "Asia/Ho_Chi_Minh"}).format(new Date());
  const [period, set] = useState(() => new URLSearchParams(range(today, today)).toString());
  const [error, fail] = useState("");
  const [revision, refresh] = useState(0);
  const [notice, show] = useState("");
  const ctx = {
    id,
    base: "/api/attendance/employees/" + id,
    period,
    revision,
    done: (text: string) => {show(text); refresh(n => n + 1); updated?.();},
  };
  return (
    <>
      <form className="ws-tools" onSubmit={e => {
        e.preventDefault();
        const data = new FormData(e.currentTarget);
        try {
          set(new URLSearchParams(range(String(data.get("from")), String(data.get("last")))).toString());
          fail("");
          show("");
          refresh(n => n + 1);
        } catch (error) {fail(message(error));}
      }}>
        <label>Từ ngày<DateTimeField name="from" defaultValue={today} required /></label>
        <label>Đến ngày<DateTimeField name="last" defaultValue={today} required /></label>
        <button className="button button-primary">Tra cứu</button>
      </form>
      {error && <Alert>{error}</Alert>}
      {notice && <Alert type="success" onClose={() => show("")}>{notice}</Alert>}
      <section key={period + revision}>
        {mode === "exceptions" ? <Exceptions {...ctx} /> : mode === "missing" ? <Missing {...ctx} /> : <Logs {...ctx} />}
      </section>
    </>
  );
}

function EmployeeDay({id, name, day, revision, done, close}: {
  id: number; name: string; day: string; revision: number; done: (text: string) => void; close: () => void;
}) {
  const base = "/api/attendance/employees/" + id;
  const period = new URLSearchParams({from: day, to: nextDate(day)}).toString();
  const {data, state} = useData<{days: Day[]}>(base + "/results?" + period, revision);
  const result = data?.days[0];
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => {
    const previous = document.activeElement;
    heading.current?.focus();
    return () => {if (previous instanceof HTMLElement && previous.isConnected) previous.focus();};
  }, []);
  return (
    <section className="panel am-detail" aria-label="Tra cứu công nhân viên">
      <div className="am-navigation">
        <h2 ref={heading} tabIndex={-1}>{name} · {date(day)}</h2>
        <button type="button" className="button button-secondary" onClick={close}>Đóng tra cứu</button>
      </div>
        {state}
        {result && (
          <>
            <h3>Kết quả tính hiện hành</h3>
            <p>{label(result.status)}</p>
            {result.calculation && (
              <>
                <p>Lịch #{result.calculation.scheduleId} · Lần tính {result.calculation.revisionNo} · {timestamp(result.calculation.calculatedAt)}</p>
                <p>{result.calculation.reason}</p>
                {result.calculation.results.map(shift => (
                  <section key={shift.slot}>
                    <h3>{label(shift.slot)} · {label(shift.requirement)}</h3>
                    <p>{outcome(shift)} · {eventTime(shift.effectiveCheckIn)} – {eventTime(shift.effectiveCheckOut)} · {duration(shift.normalWorkingSeconds)}</p>
                    <p>Muộn {shift.lateSeconds ?? "—"} giây {shift.lateViolation && "(vi phạm)"} · Về sớm {shift.earlyLeaveSeconds ?? "—"} giây {shift.earlyLeaveViolation && "(vi phạm)"}</p>
                  </section>
                ))}
                {result.calculation.matches.map(match => <p key={match.logId}>#{match.logId} · {timestamp(match.eventAt)} · {label(match.status)}</p>)}
              </>
            )}
            {result.openBlockingIssues.map(issue => <p key={issue.id}>Chặn #{issue.id} · {issue.code}</p>)}
            <Logs key={revision} id={id} base={base} period={period} revision={revision} done={done} />
            <Tasks id={id} base={base} period={period} revision={revision} done={done} />
          </>
        )}
    </section>
  );
}

function Logs(ctx: Context) {
  const { base, period } = ctx;
  const [page, turn] = useState(0),
    [log, open] = useState<Log>(),
    [rev, set] = useState(0);
  const list = useData<{ logs: Page<Log> }>(
    base + "/logs?" + period + "&page=" + page,
  );
  const history = useData<{ raw: Version; revisions: Page<Version> }>(
    log ? base + "/logs/" + log.logId + "?page=" + rev : null,
  );
  return (
    <>
      <h3>Dữ liệu chấm công</h3>
      <Manual ctx={ctx} />
      {list.state}
      {list.data && (
        <>
          {!list.data.logs.total && <p>Chưa có lượt chấm công.</p>}
          {list.data.logs.items.map((l) => (
            <div className="am-line" key={l.logId}>
              <span>
                #{l.logId} · {timestamp(l.effective.eventAt)} ·{" "}
                {label(l.eventType)} · {label(l.source)}{" "}
                {l.effective.voided && " · Đã hủy"}
              </span>
              <button
                className="text-button"
                onClick={() => {
                  set(0);
                  open(l);
                }}
              >
                Lịch sử
              </button>
              <Manual ctx={ctx} log={l} />
            </div>
          ))}
          <Pager data={list.data.logs} page={page} change={turn} />
        </>
      )}
      {log && (
        <Modal
          title={"Lịch sử lượt #" + log.logId}
          onClose={() => open(undefined)}
        >
          <div className="am-detail">
            {history.state}
            {history.data && (
              <>
                <p>
                  Gốc · {timestamp(history.data.raw.eventAt)} ·{" "}
                  {history.data.raw.reason}
                </p>
                {history.data.revisions.items.map((r) => (
                  <p key={r.revisionNo}>
                    Phiên {r.revisionNo} · {timestamp(r.eventAt)} ·{" "}
                    {r.voided ? "Đã hủy" : "Ghi nhận"} bởi #{r.actorId} lúc{" "}
                    {timestamp(r.recordedAt)} · {r.reason}
                  </p>
                ))}
                <Pager data={history.data.revisions} page={rev} change={set} />
              </>
            )}
          </div>
        </Modal>
      )}
    </>
  );
}

function Tasks({ base, period }: Context) {
  const [revision, set] = useState(0);
  const { data, state } = useData<
    {
      workDate: string;
      state: string;
      completedSequence: number;
      requestedSequence: number;
    }[]
  >(revision ? base + "/automation?" + period : null, revision);
  const names: Record<string, string> = {
    DONE: "Hoàn thành",
    READY: "Đang chờ",
    RUNNING: "Đang tính",
    WAITING: "Chờ dữ liệu",
    FAILED: "Thất bại",
  };
  return (
    <>
      <button className="text-button" onClick={() => set((n) => n + 1)}>
        Kiểm tra tác vụ tính lại
      </button>
      {state}
      {data && !data.length && <p>Không có tác vụ trong khoảng này.</p>}
      {data?.map((t) => (
        <p key={t.workDate}>
          {date(t.workDate)} · {names[t.state] ?? t.state} ·{" "}
          {t.completedSequence}/{t.requestedSequence}
        </p>
      ))}
    </>
  );
}
