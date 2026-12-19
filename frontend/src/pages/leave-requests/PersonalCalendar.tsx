import { useState } from "react";
import { Alert, TableScroll } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useData } from "../my-attendance/data";
import { date, time } from "../my-attendance/format";
import { statuses, types, units } from "./data";

type CalendarEvent = {
  requestId: number;
  requestCode: string;
  leaveType: string;
  unit: string;
  status: string;
  cancellationPending: boolean;
};
type CalendarDay = {
  date: string;
  kind: string;
  shifts: { unit: string; start: string; end: string }[];
  events: CalendarEvent[];
};
type CalendarData = { today: string; month: string; days: CalendarDay[] };

const weekdays = ["Thứ 2", "Thứ 3", "Thứ 4", "Thứ 5", "Thứ 6", "Thứ 7", "Chủ nhật"];
const dayLabels: Record<string, string> = {
  PUBLIC_HOLIDAY: "Ngày lễ",
  COMPANY_DAY_OFF: "Ngày nghỉ công ty",
  SUNDAY_OFF: "Nghỉ Chủ nhật",
  PATTERN_OFF: "Nghỉ theo lịch",
  UNCONFIRMED: "Chưa xác nhận đủ ca",
  OUTSIDE_EMPLOYMENT: "Ngoài thời gian làm việc",
};
const eventTone = (status: string) => status === "APPROVED" ? "approved" : status === "DRAFT" ? "draft" : "pending";

function moveMonth(month: string, offset: number) {
  const day = new Date(month + "-01T00:00:00Z");
  day.setUTCMonth(day.getUTCMonth() + offset);
  return day.toISOString().slice(0, 7);
}

export function PersonalCalendar({ revision }: { revision: number }) {
  const [month, select] = useState("");
  const [jump, showJump] = useState(false);
  const [jumpError, failJump] = useState("");
  const { data, state } = useData<CalendarData>("/api/me/leave/calendar" + (month ? "?month=" + month : ""), revision);
  const displayed = month || data?.month;
  const title = displayed ? "Tháng " + displayed.split("-").reverse().join("/") : "Lịch nghỉ cá nhân";

  return (
    <section className="panel ws-panel personal-calendar" aria-labelledby="personal-calendar-heading">
      <div className="personal-calendar-header">
        <h2 id="personal-calendar-heading">{title}</h2>
        <div className="ws-tools" role="group" aria-label="Điều hướng tháng">
          <button type="button" className="button button-secondary" disabled={!displayed || displayed === "0001-01"}
            onClick={() => displayed && select(moveMonth(displayed, -1))}>Tháng trước</button>
          <button type="button" className="button button-secondary" onClick={() => select("")}>Hôm nay</button>
          <button type="button" className="button button-secondary" disabled={!displayed || displayed === "9999-11"}
            onClick={() => displayed && select(moveMonth(displayed, 1))}>Tháng sau</button>
          <button type="button" className="text-button" aria-expanded={jump} aria-controls="personal-calendar-jump"
            onClick={() => { failJump(""); showJump(!jump); }}>Chọn tháng</button>
        </div>
      </div>
      {jump && <form className="ws-tools" id="personal-calendar-jump" onSubmit={(event) => {
        event.preventDefault();
        const value = String(new FormData(event.currentTarget).get("month"));
        if (value < "0001-01" || value > "9999-11") {
          failJump("Chọn tháng trong phạm vi lịch được hỗ trợ.");
          return;
        }
        failJump("");
        select(value);
        showJump(false);
      }}>
        <label>Tháng<DateTimeField key={displayed} name="month" kind="month" defaultValue={displayed} required /></label>
        <button className="button button-secondary">Xem tháng</button>
      </form>}
      {jump && jumpError && <Alert>{jumpError}</Alert>}
      {state}
      {data && <>
        <p className="personal-calendar-scroll-note">Cuộn ngang để xem đủ các ngày trong tuần.</p>
        <MonthGrid data={data} />
      </>}
      <ul className="personal-calendar-legend" aria-label="Chú giải lịch nghỉ">
        <li className="personal-calendar-approved">Đã duyệt</li>
        <li className="personal-calendar-pending">Đang chờ duyệt</li>
        <li className="personal-calendar-draft">Nháp</li>
        <li className="personal-calendar-off">Ngày nghỉ theo lịch</li>
        <li className="personal-calendar-holiday">Ngày lễ, nghỉ công ty</li>
      </ul>
    </section>
  );
}

function MonthGrid({ data }: { data: CalendarData }) {
  const first = new Date(data.month + "-01T00:00:00Z");
  const offset = (first.getUTCDay() + 6) % 7;
  const weeks = Array.from({ length: Math.ceil((offset + data.days.length) / 7) }, (_, week) =>
    Array.from({ length: 7 }, (_, day) => data.days[week * 7 + day - offset]),
  );
  return (
    <TableScroll label="Lưới lịch nghỉ cá nhân" className="personal-calendar-scroll">
      <table className="personal-calendar-grid">
        <thead><tr>{weekdays.map((day) => <th key={day} scope="col">{day}</th>)}</tr></thead>
        <tbody>{weeks.map((week, index) => <tr key={index}>{week.map((day, dayIndex) => day ? (
          <CalendarCell key={day.date} day={day} today={day.date === data.today} />
        ) : <td key={dayIndex} aria-hidden="true" className="personal-calendar-blank" />)}</tr>)}</tbody>
      </table>
    </TableScroll>
  );
}

function CalendarCell({ day, today }: { day: CalendarDay; today: boolean }) {
  const holiday = ["PUBLIC_HOLIDAY","COMPANY_DAY_OFF"].includes(day.kind);
  const off = ["PATTERN_OFF","SUNDAY_OFF"].includes(day.kind);
  const tone = holiday ? "personal-calendar-holiday" : off ? "personal-calendar-off" : undefined;
  const shifts = day.shifts.toSorted((first,second) => first.start.localeCompare(second.start));
  return (
    <td className={tone} data-today={today || undefined}>
      <time dateTime={day.date} aria-label={date(day.date)} aria-current={today ? "date" : undefined}>{Number(day.date.slice(-2))}</time>
      {dayLabels[day.kind] && <p>{dayLabels[day.kind]}</p>}
      {shifts.length > 0 && <ul aria-label="Ca làm việc">
        {shifts.map((shift) => <li key={shift.unit}>{units[shift.unit]} · {time(shift.start)}–{time(shift.end)}</li>)}
      </ul>}
      {day.events.length > 0 && <ul aria-label="Đơn nghỉ trong ngày">
        {day.events.map((event) => (
          <li key={event.requestId} className={"personal-calendar-" + eventTone(event.status)} title={event.requestCode}>
            <strong>{types[event.leaveType]} · {units[event.unit]}</strong>
            <span>{statuses[event.status]}</span>
            {event.cancellationPending && <span>Yêu cầu hủy đang chờ</span>}
          </li>
        ))}
      </ul>}
    </td>
  );
}
