import { CreationHistory, type Creation } from "./common";
import { DateTimeField } from "../../components/DateTimeField";
import { useState } from "react";
import { useAuth } from "../../context/AuthContext";
import { Alert } from "../../components/Common";
import { WorkDays } from "./WorkDays";
import { EmployeePicker } from "./EmployeePicker";
import { scheduleName, root, post, useList, date } from "./data";
import { type Schedule } from "./Schedules";

import type { Employee, Department, PageResult } from "../../types";
import { Table, Add, Editor } from "./common";

type Assignment = Creation & {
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
export function Assignments({
  canAssign,
  canSeeDays,
}: {
  canAssign: boolean;
  canSeeDays: boolean;
}) {
  const { can } = useAuth();
  if (!canAssign || !can("employee.view"))
    return (
      <EmployeePicker>
        {(id) => (
          <>
            {canAssign && <Timeline id={id} />}
            {canSeeDays && (
              <>
                <h2>Lịch nhân viên</h2>
                <WorkDays id={id} />
              </>
            )}
          </>
        )}
      </EmployeePicker>
    );
  return <Directory canSeeDays={canSeeDays} />;
}
function Directory({ canSeeDays }: { canSeeDays: boolean }) {
  const [showDays, openDays] = useState(false);
  const { can } = useAuth();
  const departments = useList<Department[]>("/api/departments");
  const catalog = useList<Schedule[]>(
    can("attendance.manage_schedule", ["ORGANIZATION"])
      ? root + "work-schedules"
      : null,
  );
  const [search, find] = useState(""),
    [department, filter] = useState(""),
    [page, go] = useState(0);
  const [schedule, select] = useState(""),
    [day, asOf] = useState(""),
    [target, pick] = useState<Employee>(),
    [revision, reload] = useState(0);
  const query = new URLSearchParams({ search, page: String(page), size: "10" });
  if (department) query.set("departmentId", department);
  const people = useList<PageResult<Employee>>("/api/employees?" + query);
  const [creating, create] = useState(false);
  function reset() {
    go(0);
    pick(undefined);
    create(false);
  }
  return (
    <>
      <div className="panel ws-panel">
        <div className="ws-bar">
          <h2>Phân công lịch làm việc</h2>
          {people.data?.items.length &&
          (!can("attendance.manage_schedule", ["ORGANIZATION"]) ||
            catalog.data) ? (
            <Add click={() => create(true)}>Phân công lịch</Add>
          ) : null}
        </div>
        <form
          className="ws-tools"
          onSubmit={(e) => {
            e.preventDefault();
            reset();
            find(String(new FormData(e.currentTarget).get("person")).trim());
          }}
        >
          <label>
            Tìm nhân viên
            <input
              name="person"
              type="search"
              placeholder="Tên hoặc mã nhân viên"
            />
          </label>
          <label>
            Phòng ban
            <select
              value={department}
              onChange={(e) => {
                reset();
                filter(e.target.value);
              }}
            >
              <option value="">Tất cả trong phạm vi</option>
              {departments.data?.map((d) => (
                <option key={d.id} value={d.id}>
                  {d.name}
                </option>
              ))}
            </select>
          </label>
          {catalog.data && (
            <label>
              Lịch trên trang này
              <select
                value={schedule}
                onChange={(e) => {
                  select(e.target.value);
                  pick(undefined);
                }}
              >
                <option value="">Tất cả lịch</option>
                {catalog.data.map((item) => (
                  <option key={item.id} value={item.id}>
                    {scheduleName(item)}
                  </option>
                ))}
              </select>
            </label>
          )}
          <label>
            Tại ngày
            <DateTimeField onValue={asOf} />
          </label>
          <button className="button button-secondary">Tìm kiếm</button>
        </form>
        {revision > 0 && <Alert type="success">Đã cập nhật phân công.</Alert>}
        {departments.state}
        {catalog.state}
        {people.state}
        {people.data && (
          <>
            {creating && (
              <AssignmentEditor
                people={people.data.items}
                schedules={catalog.data}
                close={() => create(false)}
                saved={() => {
                  create(false);
                  pick(undefined);
                  reload((n) => n + 1);
                }}
              />
            )}
            <div className="ws-assign-results">
              <Table
                heads={[
                  "Nhân viên",
                  "Lịch làm việc",
                  "Hiệu lực từ",
                  "Đến trước",
                  "Thao tác",
                ]}
                rows={people.data.items.map((person) => (
                  <AssignmentRow
                    key={person.id}
                    person={person}
                    day={day}
                    schedule={schedule}
                    catalog={catalog.data}
                    revision={revision}
                    canSeeDays={canSeeDays}
                    choose={(days) => {
                      openDays(days);
                      pick(person);
                      requestAnimationFrame(() =>
                        document
                          .getElementById("ws-history")
                          ?.scrollIntoView({ block: "center" }),
                      );
                      create(false);
                    }}
                  />
                ))}
              />
              {schedule && people.data.items.length > 0 && (
                <p className="ws-filter-empty">
                  Không có lịch phù hợp trên trang này. Thử trang khác hoặc đổi
                  bộ lọc.
                </p>
              )}
            </div>
            {people.data.total > people.data.size && (
              <div className="ws-bar">
                <button
                  className="text-button"
                  disabled={!page}
                  onClick={() => {
                    pick(undefined);
                    go(page - 1);
                  }}
                >
                  Trước
                </button>
                Trang {page + 1} /{" "}
                {Math.ceil(people.data.total / people.data.size)}
                <button
                  className="text-button"
                  disabled={(page + 1) * people.data.size >= people.data.total}
                  onClick={() => {
                    pick(undefined);
                    go(page + 1);
                  }}
                >
                  Sau
                </button>
              </div>
            )}
          </>
        )}
        <p className="ws-note">
          <strong>Lịch sử phân công</strong>Mỗi thời điểm chỉ áp dụng một lịch
          cho mỗi nhân viên. Nếu bỏ trống ngày, bảng hiển thị phân công cuối
          cùng, kể cả lịch sắp áp dụng.
        </p>
      </div>
      {target && (
        <div className="panel ws-panel" id="ws-history" key={target.id}>
          <div className="ws-bar">
            <h2>
              {showDays && "Lịch nhân viên · "}
              {target.fullName} · {target.employeeCode}
            </h2>
            <button className="text-button" onClick={() => pick(undefined)}>
              Đóng
            </button>
          </div>
          {showDays && canSeeDays ? (
            <WorkDays id={target.id} />
          ) : (
            <Timeline
              id={target.id}
              employee={target.fullName + " · " + target.employeeCode}
              changed={() => reload((n) => n + 1)}
            />
          )}
        </div>
      )}
    </>
  );
}
function AssignmentRow({
  person,
  day,
  schedule,
  catalog,
  revision,
  canSeeDays,
  choose,
}: {
  person: Employee;
  day: string;
  schedule: string;
  catalog?: Schedule[];
  revision: number;
  canSeeDays: boolean;
  choose: (days: boolean) => void;
}) {
  const rows = useList<Assignment[]>(
    root +
      "employees/" +
      person.id +
      "/schedule-assignments" +
      (day ? "?effectiveOn=" + day : ""),
    revision,
  );
  const row = day ? rows.data?.[0] : rows.data?.find((a) => !a.effectiveTo);
  if (schedule && rows.data && row?.scheduleId !== Number(schedule))
    return null;
  const item = catalog?.find((s) => s.id === row?.scheduleId);
  return (
    <tr>
      <td>
        {person.fullName}
        <small>{person.employeeCode}</small>
      </td>
      <td>
        {rows.state ??
          (item
            ? scheduleName(item)
            : row
              ? "Lịch #" + row.scheduleId
              : "Chưa phân công")}
      </td>
      <td>{row ? date(row.effectiveFrom) : "—"}</td>
      <td>{row ? date(row.effectiveTo) : "—"}</td>
      <td>
        <button className="text-button" onClick={() => choose(false)}>
          Xem lịch sử
        </button>
        {canSeeDays && (
          <button className="text-button" onClick={() => choose(true)}>
            Xem lịch
          </button>
        )}
      </td>
    </tr>
  );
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
function Timeline({
  id,
  employee,
  changed,
}: {
  id: number;
  employee?: string;
  changed?: () => void;
}) {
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
          <p className="ws-note">
            <strong>Phạm vi phân công</strong>Chỉ thay đổi lịch trong phạm vi
            được phép. Phân công cũ kết thúc ngay trước ngày hiệu lực mới.
          </p>
          <CreationHistory
            entries={rows.data.map((a) => ({
              ...a,
              title: label(a.scheduleId),
            }))}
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
        <AssignmentEditor
          id={id}
          employee={employee}
          assignment={edit}
          schedules={schedules.data}
          close={() => set(undefined)}
          saved={() => {
            set(undefined);
            changed?.();
            reload((n) => n + 1);
          }}
        />
      )}
    </>
  );
}
function AssignmentEditor({
  id: fixed,
  employee,
  people,
  assignment,
  schedules,
  close,
  saved,
}: {
  id?: number;
  employee?: string;
  people?: Employee[];
  assignment?: Assignment | null;
  schedules?: Schedule[];
  close: () => void;
  saved: () => void;
}) {
  const [id, select] = useState(fixed),
    [from, setFrom] = useState("");
  const rows = useList<Assignment[]>(
    people && id ? root + "employees/" + id + "/schedule-assignments" : null,
  );
  const edit = people
    ? rows.data?.length === 0
      ? null
      : rows.data?.find((a) => !a.effectiveTo)
    : assignment;
  function label(id: number) {
    const s = schedules?.find((item) => item.id === id);
    return s ? scheduleName(s) : "Lịch #" + id;
  }
  return (
    <Editor
      key={id ?? "none"}
      afterReason={
        (edit || people) && (
          <label className="wide">
            Ngày kết thúc lịch cũ (không bao gồm)
            <input
              readOnly
              value={
                edit === undefined
                  ? "Chưa xác định"
                  : !edit
                    ? "Không có lịch cần thay"
                    : from
                      ? date(from)
                      : "Theo ngày hiệu lực mới"
              }
            />
          </label>
        )
      }
      submit={edit ? "Đổi lịch" : "Phân công lịch"}
      hint={
        <>
          <strong>Phạm vi áp dụng</strong>Chọn ngày hiệu lực trong tương lai.
          Kiểm tra chu kỳ công sau khi phân công để phát hiện lịch chưa được bao
          phủ.
        </>
      }
      title={edit ? "Đổi lịch làm việc" : "Phân công lịch"}
      close={close}
      disabled={!id || edit === undefined}
      save={async (v) => {
        if (!id || edit === undefined) return;
        const path = "employees/" + id + "/schedule-assignments";
        const body = {
          scheduleId: Number(v.scheduleId),
          effectiveFrom: v.effectiveFrom,
          reason: v.reason,
        };
        await post(
          path + (edit ? "/change" : ""),
          edit ? { ...body, expectedAssignmentId: edit.id } : body,
        );
        saved();
      }}
    >
      <label className="wide">
        Nhân viên
        {people ? (
          <select
            value={id ?? ""}
            required
            onChange={(e) => {
              select(Number(e.target.value) || undefined);
              setFrom("");
            }}
          >
            <option value="">Chọn nhân viên trên trang</option>
            {people.map((p) => (
              <option value={p.id} key={p.id}>
                {p.fullName} · {p.employeeCode}
              </option>
            ))}
          </select>
        ) : (
          <input readOnly value={employee ?? "Nhân viên #" + id} />
        )}
      </label>
      <label className="wide">
        Phân công cuối cùng
        <input
          readOnly
          value={
            !id
              ? "Chọn nhân viên để xem"
              : edit === undefined
                ? "Chưa xác định"
                : edit
                  ? label(edit.scheduleId) + " · Từ " + date(edit.effectiveFrom)
                  : "Chưa có lịch"
          }
        />
      </label>
      {rows.state}
      {id && rows.data?.length && !edit ? (
        <Alert type="warning">Kiểm tra lịch sử trước khi đổi lịch.</Alert>
      ) : null}
      <ScheduleField key={id} items={schedules} />
      <label className="wide">
        Hiệu lực từ
        <DateTimeField
          key={id}
          kind="date"
          required
          name="effectiveFrom"
          onValue={setFrom}
        />
      </label>
    </Editor>
  );
}
