import "../schedules/schedule.css";
import { useLayoutEffect, useRef, useState } from "react";
import { Link } from "react-router-dom";
import { Alert, PageHeader, Pagination } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import { canOpenRoute, nonSelfScopes } from "../../routes/permissions";
import { EmployeePicker } from "../schedules/EmployeePicker";
import { message } from "../my-attendance/data";
import { range } from "../my-attendance/format";
import { EmployeeDay } from "./EmployeeDay";
import { Exceptions } from "./Exceptions";
import { Devices } from "./Devices";
import { Missing } from "./Missing";
import { ManualLogDialog } from "./Manual";
import type { Page, WorkSelection } from "./attendanceDayData";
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
  const [person, selectPerson] = useState<WorkSelection>();
  const returnFocus = useRef<string>(undefined);
  const [revision, refresh] = useState(0);
  const [notice, show] = useState("");
  const daily = useDailyAttendance(revision, tab === "daily");
  const canApprove = can("attendance.approve_device_change", nonSelfScopes);
  const canEnter = can("attendance.manual_entry", nonSelfScopes);
  const dailyTab = tab === "daily";
  const workDate = daily.data?.workDate ?? (daily.filters.workDate || daily.options?.workDate);
  const done = (text: string) => {show(text); refresh(n => n + 1);};
  useLayoutEffect(() => {
    if (person || !returnFocus.current) return;
    const button = document.getElementById(returnFocus.current);
    if (button) {
      button.focus();
      returnFocus.current = undefined;
    }
  }, [person, daily.data]);

  function changeTab(target: keyof typeof tabs) {
    go(target);
    showManual(false);
    selectPerson(undefined);
    show("");
  }

  if (person) return <div className="page am">
    <EmployeeDay key={person.employee.id + person.day + person.slot} selection={person} revision={revision}
      back={() => selectPerson(undefined)} refresh={() => refresh(n => n + 1)} saved={done} />
  </div>;

  return (
    <div className="page am">
      <PageHeader title="Quản lý chấm công" description={tab === "exceptions" ? "Rà soát ngoại lệ trước khi chốt kỳ công."
        : "Theo dõi ca làm việc, kết quả chấm công và ngoại lệ."}
        action={dailyTab && canEnter && workDate && (
          <button className="button button-secondary" onClick={() => showManual(true)}>
            + Nhập thủ công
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
      {dailyTab ? (
        <>
          <DailyAttendance {...daily} open={(employee, day, slot) => {
            returnFocus.current = `am-open-${employee.id}-${slot}`;
            selectPerson({employee,day,slot});
          }} />
          <div className="am-navigation">
            {canOpenRoute(account?.grants, "schedules") && <Link className="button button-secondary" to="/work-schedules">Lịch làm việc và chốt công</Link>}
            <button className="button button-secondary" onClick={() => changeTab("exceptions")}>Xem ngoại lệ</button>
          </div>
        </>
      ) : tab === "devices" && canApprove ? (
        <Devices />
      ) : tab === "exceptions" ? (
        <Exceptions initialDate={workDate ?? ""} revision={revision} saved={done} />
      ) : tab === "missing" ? (
        <EmployeePicker>{id => <EmployeeWorkspace id={id} day={workDate ?? ""} />}</EmployeePicker>
      ) : null}
      {manual && workDate && <ManualLogDialog initialDate={workDate} businessDate={daily.data?.businessDate ?? workDate}
        mode="create" close={() => showManual(false)} refresh={() => {showManual(false);refresh(n => n + 1);}}
        saved={text => {showManual(false);done(text);}} />}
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

export type { Page } from "./attendanceDayData";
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
function EmployeeWorkspace({ id, day }: {
  id: number; day: string;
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
    done: (text: string) => {show(text); refresh(n => n + 1);},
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
        <Missing {...ctx} />
      </section>
    </>
  );
}
