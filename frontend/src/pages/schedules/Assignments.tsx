import { DateTimeField } from "../../components/DateTimeField";
import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { Alert } from "../../components/Common";
import { EmployeePicker } from "./EmployeePicker";
import { scheduleName, root, post, useList, date } from "./data";
import { type Schedule } from "./Schedules";

import { Table, Add, Editor } from "./common";

type Assignment = {
  id: number;
  scheduleId: number;
  effectiveFrom: string;
  effectiveTo: string | null;
  reason: string;
  configurationIssues: {
    id: number;
    state: string;
    blocking: boolean;
    details: string;
  }[];
};
export function Assignments() {
  return <EmployeePicker>{(id) => <Timeline id={id} />}</EmployeePicker>;
}
export function ScheduleField({ items }: { items?: Schedule[] }) {
  return (
    <label className="wide">
      {items ? "Lịch và phiên bản" : "ID phiên bản lịch"}
      {items ? (
        <select required name="scheduleId" defaultValue="">
          <option value="">Chọn lịch</option>
          {items.map((s) => (
            <option value={s.id} key={s.id}>
              {scheduleName(s)}
            </option>
          ))}
        </select>
      ) : (
        <input type="number" min={1} required name="scheduleId" />
      )}
    </label>
  );
}
function Timeline({ id }: { id: number }) {
  const { can } = useAuth();
  const catalog = can("attendance.manage_schedule", ["ORGANIZATION"]);
  const schedules = useList<Schedule[]>(
    catalog ? root + "work-schedules" : null,
  );
  const path = "employees/" + id + "/schedule-assignments";
  const [version, reload] = useState(0),
    [edit, set] = useState<Assignment | null>();
  const rows = useList<Assignment[]>(root + path, version);
  const label = (id: number) => {
    const s = schedules.data?.find((s) => s.id === id);
    return s ? scheduleName(s) : "Lịch #" + id;
  };
  return (
    <>
      {version > 0 && <Alert type="success">Đã lưu phân công.</Alert>}
      {schedules.state}
      {rows.state}
      {rows.data && (
        <>
          <div className="ws-bar">
            <h2>Lịch sử phân công</h2>
            {!rows.data.length && (!catalog || schedules.data) && (
              <Add click={() => set(null)}>Phân công</Add>
            )}
          </div>
          <Table
            heads={[
              "Phiên bản lịch",
              "Hiệu lực từ",
              "Đến trước",
              "Lý do",
              "Thao tác",
            ]}
            rows={rows.data.map((a) => (
              <tr key={a.id}>
                <td>{label(a.scheduleId)}</td>
                <td>{date(a.effectiveFrom)}</td>
                <td>{date(a.effectiveTo)}</td>
                <td>{a.reason}</td>
                <td>
                  {!a.effectiveTo && (!catalog || schedules.data) && (
                    <button className="text-button" onClick={() => set(a)}>
                      Đổi lịch
                    </button>
                  )}
                </td>
              </tr>
            ))}
          />
          {rows.data.map((a) =>
            a.configurationIssues.map((i) => (
              <Alert key={i.id} type={i.blocking ? "warning" : "info"}>
                {label(a.scheduleId)} · {i.state} · {i.details}
              </Alert>
            )),
          )}
        </>
      )}
      {edit !== undefined && (
        <Editor
          title={edit ? "Đổi lịch làm việc" : "Phân công lịch"}
          close={() => set(undefined)}
          save={async (v) => {
            const body = {
              scheduleId: Number(v.scheduleId),
              effectiveFrom: v.effectiveFrom,
              reason: v.reason,
            };
            await post(
              path + (edit ? "/change" : ""),
              edit ? { ...body, expectedAssignmentId: edit.id } : body,
            );
            set(undefined);
            reload((n) => n + 1);
          }}
        >
          <strong className="wide">
            Nhân viên #{id}
            {edit ? " · Thay " + label(edit.scheduleId) : ""}
          </strong>
          <ScheduleField items={schedules.data} />
          <label className="wide">
            Hiệu lực từ
            <DateTimeField kind="date" required name="effectiveFrom" />
          </label>
          <small className="wide">
            Chọn ngày trong tương lai. Khi thay đổi, phân công cũ kết thúc trước
            ngày hiệu lực mới.
          </small>
        </Editor>
      )}
    </>
  );
}
