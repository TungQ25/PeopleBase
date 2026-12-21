import { Requests } from "./Requests";
import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { Alert, PageHeader } from "../../components/Common";
import { root, useData } from "./data";
import type { CheckinReceipt, Overview } from "./types";
import { History } from "./History";
import type { HistoryRow } from "./History";
import { MissingRequest } from "./MissingRequest";
import { DeviceChangeRequest } from "./Devices";
import { AttendanceDateFilter, AttendanceSummary, PeriodPicker } from "./AttendanceOverview";
import { displayedPeriod, sameDates, selectPeriod, type OverviewSelection } from "./overview";
import { TodayAttendance } from "./TodayAttendance";
import "./attendance.css";

export function AttendancePage() {
  const { account } = useAuth();
  return account?.employeeId ? <Attendance key={JSON.stringify([account.accountId, account.employeeId, account.grants])} /> : null;
}
function Attendance() {
  const { can } = useAuth();
  const [requestDate, showRequests] = useState<string>();
  const requests = !!requestDate;
  const [selection, select] = useState<OverviewSelection>();
  const [revision, refresh] = useState(0);
  const [missing, setMissing] = useState<HistoryRow | true | null>(null);
  const [deviceChange, showDeviceChange] = useState(false);
  const [notice, setNotice] = useState("");
  const [receipt, showReceipt] = useState<CheckinReceipt>();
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
  const deviceChangeAllowed = can("attendance.create_device_change", ["SELF"]) && can("attendance.view_device", ["SELF"]);
  const requestDeviceChange = deviceChangeAllowed ? () => showDeviceChange(true) : undefined;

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
        action={requests ? (
          <div className="ma-toolbar">
            {missingButton}
            {requestDeviceChange && <button className="button button-primary" onClick={requestDeviceChange}>Yêu cầu đổi thiết bị</button>}
          </div>
        ) : (
          <PeriodPicker periods={periods} current={initial.data && displayedPeriod(initial.data)}
            value={custom ? "custom" : selection?.kind === "period" ? String(selection.id) : "default"}
            disabled={!initial.data} change={choose} />
        )} />
      <nav className="page-tabs page-tabs-filled" aria-label="Chấm công cá nhân">
        <button aria-current={!requests ? "page" : undefined} onClick={() => showRequests(undefined)}>Tổng quan</button>
        <button aria-current={requests ? "page" : undefined} disabled={!initial.data && !requestDate}
          onClick={() => showRequests(initial.data?.businessDate ?? requestDate)}>Đơn của tôi</button>
      </nav>
      {notice && <Alert type="success" onClose={() => setNotice("")}>{notice}</Alert>}
      {requestDate ? <Requests today={requestDate} revision={revision} saved={saved} /> : (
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
              <TodayAttendance day={initial.data.today} timezone={initial.data.timezone} revision={revision}
                receipt={receipt} saved={saved} requestDeviceChange={requestDeviceChange}
                recorded={result => { showReceipt(result); refresh(n => n + 1); }} />
            </div>
          )}
        </>
      )}
      {initial.data && missing && (
        <MissingRequest initialDate={missing === true ? initial.data.businessDate : missing.day.workDate}
          initialShiftId={missing === true ? undefined : missing.shift.scheduledShiftId}
          close={() => setMissing(null)} saved={saved} />
      )}
      {deviceChangeAllowed && deviceChange && (
        <DeviceChangeRequest revision={revision} close={() => showDeviceChange(false)} saved={saved} />
      )}
    </div>
  );
}
