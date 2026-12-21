import "../schedules/schedule.css";
import { useLayoutEffect, useRef, useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { Alert, PageHeader } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { canOpenRoute, nonSelfScopes } from "../../routes/permissions";
import { EmployeeDay } from "./EmployeeDay";
import { Exceptions } from "./Exceptions";
import { Devices } from "./Devices";
import { Missing } from "./Missing";
import { CreateMissingRequest } from "./CreateMissingRequest";
import { ManualLogDialog } from "./Manual";
import type { WorkSelection } from "./attendanceDayData";
import { DailyAttendance } from "./DailyAttendance";
import { useDailyAttendance } from "./dailyAttendanceData";
import "./management.css";

const tabs = {
  daily: "Chấm công theo ngày",
  exceptions: "Ngoại lệ",
  missing: "Đơn bổ sung",
  devices: "Đơn đổi thiết bị",
};
const descriptions = {
  daily:"Theo dõi ca làm việc, kết quả chấm công và ngoại lệ.",
  exceptions:"Rà soát ngoại lệ trước khi chốt kỳ công.",
  missing:"Duyệt và theo dõi việc áp dụng đơn bổ sung chấm công.",
  devices:"Xử lý đơn đổi thiết bị chấm công.",
};

export function Management() {
  const { account } = useAuth();
  return account && <ManagementWorkspace key={JSON.stringify([account.accountId, account.grants])} />;
}
function ManagementWorkspace() {
  const { account, can } = useAuth();
  const [params] = useSearchParams();
  const [tab, go] = useState<keyof typeof tabs>(() => params.get("tab") === "missing" ? "missing" : "daily");
  const [manual, showManual] = useState(false);
  const [onBehalf, showOnBehalf] = useState(false);
  const [person, selectPerson] = useState<WorkSelection>();
  const returnFocus = useRef<string>(undefined);
  const [revision, refresh] = useState(0);
  const [notice, show] = useState("");
  const daily = useDailyAttendance(revision, tab === "daily");
  const canApprove = can("attendance.approve_device_change", nonSelfScopes);
  const canEnter = can("attendance.manual_entry", nonSelfScopes);
  const canCreateMissing = can("attendance.create_missing_request", nonSelfScopes);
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
    showOnBehalf(false);
    selectPerson(undefined);
    show("");
  }

  if (person) return <div className="page am">
    <EmployeeDay key={person.employee.id + person.day + person.slot} selection={person} revision={revision}
      back={() => selectPerson(undefined)} refresh={() => refresh(n => n + 1)} saved={done} />
  </div>;

  return (
    <div className="page am">
      <PageHeader title="Quản lý chấm công" description={descriptions[tab]}
        action={tab === "missing" && canCreateMissing ? (
          <button className="button button-primary" onClick={() => showOnBehalf(true)}>Tạo đơn thay nhân viên</button>
        ) : dailyTab && canEnter && workDate && (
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
        <Devices revision={revision} saved={done} />
      ) : tab === "exceptions" ? (
        <Exceptions initialDate={workDate ?? ""} revision={revision} saved={done} />
      ) : tab === "missing" ? (
        <Missing revision={revision} saved={done} />
      ) : null}
      {tab === "missing" && onBehalf && canCreateMissing && <CreateMissingRequest initialDate={workDate ?? ""}
        close={() => showOnBehalf(false)} saved={done} />}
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
