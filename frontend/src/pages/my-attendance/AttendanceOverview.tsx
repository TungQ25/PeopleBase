import { useState } from "react";
import { Alert } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { message } from "./data";
import { date, duration, label, nextDate, range } from "./format";
import type { OverviewSelection } from "./overview";
import type { Overview, Period } from "./types";

export function PeriodPicker({ periods, current, value, disabled, change }: {
  periods: Period[];
  current?: Period;
  value: string;
  disabled: boolean;
  change: (value: string) => void;
}) {
  return (
    <label className="ma-period-picker">
      Kỳ công
      <select value={value} disabled={disabled} onChange={event => change(event.target.value)}>
        <option value="default">{current
          ? `Kỳ hiện tại · ${date(current.startDate)} – ${date(current.endDate)}`
          : "Khoảng ngày mặc định"}</option>
        {periods.map(period => (
          <option key={period.id} value={period.id}>
            {date(period.startDate)} – {date(period.endDate)} · {label(period.state)}
          </option>
        ))}
        <option value="custom">Khoảng ngày tự chọn</option>
      </select>
    </label>
  );
}

export function AttendanceDateFilter({ dates, apply }: {
  dates: OverviewSelection["dates"];
  apply: (dates: OverviewSelection["dates"]) => void;
}) {
  const [error, setError] = useState("");
  return (
    <div className="ma-range-filter">
      <form className="ma-toolbar" onSubmit={event => {
        event.preventDefault();
        const fields = new FormData(event.currentTarget);
        try {
          apply(range(String(fields.get("from")), String(fields.get("last"))));
          setError("");
        } catch (error) {
          setError(message(error));
        }
      }}>
        <label>Từ ngày<DateTimeField name="from" defaultValue={dates.from} required /></label>
        <label>Đến hết ngày<DateTimeField name="last" defaultValue={nextDate(dates.to, -1)} required /></label>
        <button className="button button-secondary">Áp dụng khoảng ngày</button>
      </form>
      {error && <Alert>{error}</Alert>}
    </div>
  );
}

export function AttendanceSummary({ data, period, custom }: {
  data: Overview;
  period?: Period;
  custom: boolean;
}) {
  const { attendedShifts, normalWorkingSeconds, violationShifts, incompleteShifts, calculatedDays, unavailableDays } = data.summary;
  const cards = [
    { name: "Ca có mặt", value: attendedShifts },
    { name: "Thời gian làm việc ghi nhận", value: normalWorkingSeconds === null ? null : duration(normalWorkingSeconds) },
    { name: "Ca đi muộn / về sớm", value: violationShifts },
    { name: "Ca thiếu lượt", value: incompleteShifts },
  ];
  return (
    <section className="ma-summary" aria-label="Thống kê chấm công">
      <div className="summary-grid ma-summary-grid">
        {cards.map(({ name, value }) => (
          <article key={name}>
            <span>{name}</span>
            <strong>{value ?? "—"}</strong>
            <small>{value == null ? "Chưa có dữ liệu" : period ? "Kỳ đang xem" : "Khoảng ngày đang xem"}</small>
          </article>
        ))}
      </div>
      {!period && !custom && <p>Chưa có kỳ công hiện tại. Đang xem theo khoảng ngày {date(data.from)} – {date(nextDate(data.to, -1))}.</p>}
      {unavailableDays > 0 && (
        <p>{calculatedDays === 0
          ? "Chưa có kết quả chấm công hiện hành trong khoảng ngày này."
          : `Thống kê từ ${calculatedDays}/${calculatedDays + unavailableDays} ngày đã có kết quả chấm công hiện hành.`}</p>
      )}
    </section>
  );
}
