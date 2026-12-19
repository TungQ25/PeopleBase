import { useState } from "react";
import { DateTimeField } from "../../components/DateTimeField";
import { Alert } from "../../components/Common";
import { Editor } from "./common";
import { date, post, root, scheduleName, useList } from "./data";
import { assignmentOn, employeeLabel, type Assignment, type EmployeeTarget } from "./assignment";
import type { Schedule } from "./Schedules";

export function AssignmentEditor({
  people,
  initial,
  schedules,
  today,
  close,
  saved,
}: {
  people: EmployeeTarget[];
  initial?: EmployeeTarget;
  schedules?: Schedule[];
  today?: string;
  close: () => void;
  saved: (person: EmployeeTarget, result: Assignment) => void;
}) {
  const [person, selectPerson] = useState(initial);
  const [day, setDay] = useState("");
  const path = person && "employees/" + person.employeeId + "/schedule-assignments";
  const history = useList<Assignment[]>(path ? root + path : null);
  const changing = !!history.data?.length;
  const previous = day && history.data ? assignmentOn(history.data, day) : undefined;
  const current = today && history.data ? assignmentOn(history.data, today) : undefined;
  const shown = day ? previous : current;
  const shownSchedule = schedules?.find((schedule) => schedule.id === shown?.scheduleId);
  const label = shownSchedule ? scheduleName(shownSchedule) : shown ? "Lịch #" + shown.scheduleId : "—";
  const dateError = day && history.data && (
    changing && (!previous || day <= previous.effectiveFrom)
      ? "Chọn ngày nằm trong phân công cần thay và sau ngày bắt đầu của phân công đó."
      : today && (day < today || (!changing && day === today))
        ? changing ? "Ngày đổi lịch phải từ hôm nay trở đi." : "Phân công đầu tiên phải bắt đầu sau hôm nay."
        : ""
  );

  return (
    <Editor
      title={changing ? "Đổi lịch làm việc" : "Phân công lịch làm việc"}
      submit={changing ? "Lưu thay đổi" : "Phân công lịch"}
      close={close}
      disabled={!history.data || !!dateError}
      afterReason={changing && (
        <label className="wide">
          Lịch cũ kết thúc trước ngày
          <input readOnly value={previous && !dateError ? date(day) : "Theo ngày hiệu lực mới"} />
        </label>
      )}
      hint={
        <>
          <strong>Phạm vi chu kỳ. </strong>
          Thiếu chu kỳ phù hợp vẫn lưu phân công và phát sinh vấn đề cấu hình cần
          xử lý trước khi chốt công.
        </>
      }
      save={async (values) => {
        if (!person || !history.data || dateError) return;
        const scheduleId = Number(values.scheduleId);
        if (!Number.isSafeInteger(scheduleId) || scheduleId <= 0) {
          throw Error("Chọn phiên bản lịch hợp lệ.");
        }
        if (previous?.scheduleId === scheduleId) {
          throw Error("Chọn phiên bản khác với lịch đang áp dụng.");
        }
        const schedule = schedules?.find((item) => item.id === scheduleId);
        if (schedule?.availableFrom && day < schedule.availableFrom) {
          throw Error("Phiên bản lịch được dùng từ " + date(schedule.availableFrom) + ".");
        }
        const body = { scheduleId, effectiveFrom: day, reason: values.reason };
        const result = await post<Assignment>(
          path + (previous ? "/change" : ""),
          previous ? { ...body, expectedAssignmentId: previous.id } : body,
        );
        saved(person, result);
      }}
    >
      <label className="wide">
        Nhân viên
        {initial ? (
          <input readOnly value={employeeLabel(initial)} />
        ) : (
          <select
            required
            value={person?.employeeId ?? ""}
            onChange={(event) => selectPerson(people.find((item) => item.employeeId === Number(event.target.value)))}
          >
            <option value="">Chọn nhân viên trên trang</option>
            {people.map((item) => (
              <option key={item.employeeId} value={item.employeeId}>{employeeLabel(item)}</option>
            ))}
          </select>
        )}
      </label>
      {history.state && <div className="wide">{history.state}</div>}
      <label className="wide">
        {day ? "Lịch trước khi thay tại ngày hiệu lực" : "Lịch hiện tại"}
        <input readOnly value={history.data ? label : "Chưa xác định"} />
      </label>
      <label className="wide">
        {schedules ? "Lịch làm việc mới" : "ID phiên bản lịch mới"}
        {schedules ? (
          <select key={person?.employeeId} name="scheduleId" required defaultValue="">
            <option value="">Chọn lịch và phiên bản</option>
            {schedules.map((schedule) => (
              <option
                value={schedule.id}
                key={schedule.id}
                disabled={previous?.scheduleId === schedule.id ||
                  (!!day && !!schedule.availableFrom && day < schedule.availableFrom)}
              >
                {scheduleName(schedule)}
              </option>
            ))}
          </select>
        ) : (
          <input key={person?.employeeId} type="number" min={1} required name="scheduleId" />
        )}
      </label>
      <label className="wide">
        Hiệu lực từ
        <DateTimeField kind="date" required name="effectiveFrom" onValue={setDay} />
      </label>
      {dateError && <div className="wide"><Alert>{dateError}</Alert></div>}
    </Editor>
  );
}
