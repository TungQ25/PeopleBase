import { useState } from "react";
import { DateTimeField } from "../../components/DateTimeField";
import { Alert } from "../../components/Common";
import { Editor, type Saved } from "./common";
import { date, post, slots, type Slot } from "./data";
import type { Schedule } from "./Schedules";
import type { Shift } from "./Shifts";
import { firstWorkHoursConflict, shiftRevisionOn, weekdays, weeklyHours, type Day } from "./weekly";

const halves = Object.keys(slots) as Slot[];

function duration(seconds: number) {
  const minutes = Math.round(seconds / 60);
  const hours = Math.floor(minutes / 60);
  const remainder = minutes % 60;
  const label = hours + " giờ" + (remainder ? " " + remainder + " phút" : "");
  return Math.abs(seconds - minutes * 60) > 0.000001 ? "≈ " + label : label;
}

export function ScheduleEditor({
  schedule,
  shifts,
  close,
  saved,
}: {
  schedule: Schedule | null;
  shifts: Shift[];
  close: () => void;
  saved: Saved;
}) {
  const [days, setDays] = useState<Day[]>(schedule?.days ?? []);
  const [effectiveFrom, setEffectiveFrom] = useState("");
  const available = new Map(
    shifts.flatMap((shift) => {
      const revision = schedule
        ? effectiveFrom && shiftRevisionOn(shift, effectiveFrom)
        : shift.revisions.at(-1);
      return revision ? [[shift.id, revision] as const] : [];
    }),
  );
  const checkAvailability = !schedule || !!effectiveFrom;
  const unavailable = (shiftId: number) => checkAvailability && !available.has(shiftId);
  const hasUnavailable = days.some((day) => unavailable(day.shiftId));
  const hours = weeklyHours(days, available);
  const conflict = checkAvailability && firstWorkHoursConflict(
    days,
    new Map(shifts.map((shift) => [shift.id, shift.revisions])),
    effectiveFrom,
  );

  return (
    <Editor
      title={schedule ? "Chỉnh sửa lịch tuần · v" + schedule.revisionNo : "Tạo lịch tuần"}
      submit={schedule ? "Lưu phiên bản mới" : "Lưu lịch"}
      close={close}
      disabled={hasUnavailable || !!conflict}
      hint={
        <>
          <strong>Quy tắc lịch tuần. </strong>
          Chọn ca trong danh mục từ Thứ 2 đến Thứ 7. Chủ nhật nghỉ cố định.
          {schedule && " Phân công đã có tiếp tục dùng phiên bản đã chọn khi phân công."}
        </>
      }
      save={async (values) => {
        if (schedule?.availableFrom && effectiveFrom <= schedule.availableFrom) {
          throw Error("Ngày hiệu lực phải sau " + date(schedule.availableFrom) + " của phiên bản trước.");
        }
        const body = { name: values.name, reason: values.reason, days };
        await post(
          schedule ? "work-schedules/" + schedule.id + "/revisions" : "work-schedules",
          schedule ? { ...body, effectiveFrom } : { ...body, code: values.code },
        );
        saved("Đã lưu lịch " + values.name);
      }}
    >
      <label>
        Tên lịch
        <input name="name" required defaultValue={schedule?.name} maxLength={150} />
      </label>
      <label>
        Mã lịch
        <input name="code" required defaultValue={schedule?.code} readOnly={!!schedule} maxLength={50} />
      </label>
      <div className="wide">
        <h3 id="ws-week-pattern">Lịch tuần cố định</h3>
        <table className="ws-week-editor" aria-labelledby="ws-week-pattern">
          <thead>
            <tr>
              <th scope="col">Ngày</th>
              <th scope="col">Ca sáng</th>
              <th scope="col">Ca chiều</th>
            </tr>
          </thead>
          <tbody>
            {weekdays.map((weekday) => (
              <tr key={weekday}>
                <th scope="row">Thứ {weekday + 1}</th>
                {halves.map((slot) => {
                  const selected = days.find(
                    (day) => day.weekday === weekday && day.slot === slot,
                  )?.shiftId;
                  const selectedShift = shifts.find((shift) => shift.id === selected);
                  const issueId = "ws-week-unavailable-" + weekday + slot;
                  const invalid = selected !== undefined && unavailable(selected);
                  const choices = shifts.filter(
                    (shift) =>
                      shift.slot === slot && (shift.revisions.length || shift.id === selected),
                  );
                  return (
                    <td key={slot}>
                      <select
                        aria-label={"Ca " + slots[slot].toLowerCase() + " thứ " + (weekday + 1)}
                        aria-invalid={invalid || undefined}
                        aria-describedby={invalid ? issueId : undefined}
                        value={selected ?? ""}
                        onChange={(event) => {
                          const shiftId = Number(event.target.value);
                          setDays((previous) => {
                            const other = previous.filter(
                              (day) => day.weekday !== weekday || day.slot !== slot,
                            );
                            return shiftId ? [...other, { weekday, slot, shiftId }] : other;
                          });
                        }}
                      >
                        <option value="">Nghỉ</option>
                        {selected && !choices.some((choice) => choice.id === selected) && (
                          <option value={selected}>Thiếu ca #{selected}</option>
                        )}
                        {choices.map((shift) => {
                          const revision = available.get(shift.id);
                          const label = shift.name + " · " + shift.code;
                          return (
                            <option key={shift.id} value={shift.id} disabled={unavailable(shift.id)}>
                              {revision
                                ? revision.startTime.slice(0, 5) + "–" + revision.endTime.slice(0, 5) + " · " + label
                                : label}
                              {unavailable(shift.id) && " (không có phiên bản phù hợp)"}
                            </option>
                          );
                        })}
                      </select>
                      {selectedShift && (
                        <small className="ws-week-selected" aria-hidden="true">
                          {selectedShift.name} · {selectedShift.code}
                        </small>
                      )}
                      {invalid && (
                        <small className="field-error" id={issueId}>
                          Ca thiếu phiên bản phù hợp. Chọn ca khác hoặc để nghỉ.
                        </small>
                      )}
                    </td>
                  );
                })}
              </tr>
            ))}
            <tr className="ws-week-off">
              <th scope="row">Chủ nhật</th>
              <td>Nghỉ cố định</td>
              <td>Nghỉ cố định</td>
            </tr>
          </tbody>
        </table>
        {conflict && (
          <div className="ws-week-conflict">
            <Alert>
              Thứ {conflict.weekday + 1} ({date(conflict.workDate)}): Ca sáng
              phải kết thúc trước hoặc đúng lúc bắt đầu ca chiều. Chọn lại ca.
            </Alert>
          </div>
        )}
        <dl className="ws-week-hours" aria-live="polite">
          <div>
            <dt>Giờ theo ngày làm việc</dt>
            <dd>{hours ? hours.daily.map(duration).join(" / ") || "0 giờ" : "—"}</dd>
          </div>
          <div>
            <dt>Tổng giờ trong tuần</dt>
            <dd>{hours ? duration(hours.weekly) : "—"}</dd>
          </div>
        </dl>
        <small>
          {schedule
            ? effectiveFrom
              ? "Giờ tham chiếu theo phiên bản ca tại " + date(effectiveFrom) + "."
              : "Chọn ngày hiệu lực để xem giờ theo phiên bản ca."
            : "Giờ tham chiếu theo phiên bản mới nhất của ca trong danh mục."}
          {checkAvailability && !hours && " Chưa tính được tổng giờ cho các ca đã chọn."}
        </small>
      </div>
      {schedule ? (
        <label className="wide">
          Hiệu lực từ
          <DateTimeField kind="date" required name="effectiveFrom" onValue={setEffectiveFrom} />
        </label>
      ) : (
        <p className="wide ws-week-effective">
          Ngày áp dụng lịch đầu tiên được chọn khi phân công cho nhân viên.
        </p>
      )}
    </Editor>
  );
}
