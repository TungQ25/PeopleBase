import { useState } from "react";
import { Alert, Pagination } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import type { EmployeeDirectory, PageResult } from "../../types";
import { timestamp } from "../../utils/localDateTime";
import { AssignmentEditor } from "./AssignmentEditor";
import { EmployeePicker } from "./EmployeePicker";
import type { Schedule } from "./Schedules";
import { WorkDays } from "./WorkDays";
import { type Assignment, type EmployeeTarget, employeeLabel } from "./assignment";
import { Add, Table } from "./common";
import { date, root, scheduleName, useList } from "./data";

type RosterRow = EmployeeTarget & {
  scheduleId: number | null;
  effectiveFrom: string | null;
  effectiveTo: string | null;
};
type RosterPage = PageResult<RosterRow> & { businessDate: string; effectiveOn: string };

export function Assignments({ canSeeDays }: { canSeeDays: boolean }) {
  const { can } = useAuth();
  const catalog = can("attendance.manage_schedule", ["ORGANIZATION"]);
  const schedules = useList<Schedule[]>(catalog ? root + "work-schedules" : null);
  const canEdit = !catalog || !!schedules.data;
  const directory = can("employee.view");
  return (
    <div className="ws-assignments">
      {schedules.state}
      {directory ? (
        <Roster schedules={schedules.data} canEdit={canEdit} canSeeDays={canSeeDays} />
      ) : (
        <>
          <h2>Phân công lịch làm việc</h2>
          <EmployeePicker>
            {(id) => (
              <ManualAssignment
                person={{ employeeId: id, fullName: "Nhân viên #" + id }}
                schedules={schedules.data}
                canEdit={canEdit}
                canSeeDays={canSeeDays}
              />
            )}
          </EmployeePicker>
        </>
      )}
    </div>
  );
}

function scheduleLabel(id: number, schedules?: Schedule[]) {
  const schedule = schedules?.find((item) => item.id === id);
  return schedule ? scheduleName(schedule) : "Lịch #" + id;
}

function Roster({
  schedules,
  canEdit,
  canSeeDays,
}: {
  schedules?: Schedule[];
  canEdit: boolean;
  canSeeDays: boolean;
}) {
  const units = useList<Pick<EmployeeDirectory, "units">>("/api/employees?size=1");
  const departments = new Map(units.data?.units.map((unit) => [unit.departmentId, unit.departmentName]));
  const [filters, setFilters] = useState(new URLSearchParams());
  const [page, go] = useState(0);
  const [revision, reload] = useState(0);
  const [dateKey, resetDate] = useState(0);
  const [editor, setEditor] = useState<EmployeeTarget | null>();
  const [detail, show] = useState<{ person: EmployeeTarget; days: boolean }>();
  const [notice, setNotice] = useState<Assignment>();
  const query = new URLSearchParams(filters);
  query.set("page", String(page));
  const roster = useList<RosterPage>(root + "schedule-assignments?" + query, revision);
  const data = roster.data;
  return (
    <>
      <div className="ws-bar">
        <h2>Phân công lịch làm việc</h2>
        {data?.items.length && canEdit ? (
          <Add click={() => setEditor(null)}>Phân công lịch</Add>
        ) : null}
      </div>
      {notice && <AssignmentNotice result={notice} />}
      {units.state}
      <form
        className="ws-assignment-filters"
        onSubmit={(event) => {
          event.preventDefault();
          const next = new URLSearchParams();
          for (const [key, value] of new FormData(event.currentTarget)) {
            const text = String(value).trim();
            if (text) next.set(key, text);
          }
          setFilters(next);
          go(0);
          show(undefined);
          setNotice(undefined);
        }}
        onReset={() => {
          setFilters(new URLSearchParams());
          go(0);
          show(undefined);
          setNotice(undefined);
          resetDate((n) => n + 1);
        }}
      >
        <label>
          Tìm kiếm
          <input name="search" type="search" maxLength={150} placeholder="Tên hoặc mã nhân viên" />
        </label>
        <label>
          Phòng ban hiện tại
          <select name="departmentId">
            <option value="">Tất cả trong phạm vi</option>
            {[...departments].map(([id, name]) => <option key={id} value={id}>{name}</option>)}
          </select>
        </label>
        {schedules && (
          <label>
            Lịch làm việc
            <select name="scheduleId">
              <option value="">Tất cả lịch</option>
              {schedules.map((schedule) => (
                <option key={schedule.id} value={schedule.id}>{scheduleName(schedule)}</option>
              ))}
            </select>
          </label>
        )}
        <label>
          Tại ngày
          <DateTimeField key={dateKey} name="effectiveOn" />
        </label>
        <div className="ws-assignment-filter-actions">
          <button type="submit" className="button button-secondary">Áp dụng bộ lọc</button>
          <button type="reset" className="text-button">Xóa bộ lọc</button>
        </div>
      </form>
      {roster.state}
      {data && (
        <>
          <p className="ws-assignment-date">Phân công tại ngày {date(data.effectiveOn)}</p>
          <Table
            label="Kết quả phân công lịch"
            empty="Không tìm thấy nhân viên phù hợp"
            heads={["Nhân viên", "Lịch làm việc", "Hiệu lực từ", "Đến trước", "Thao tác"]}
            rows={data.items.map((person) => (
              <tr key={person.employeeId}>
                <td><strong>{person.fullName}</strong><small>{person.employeeCode}</small></td>
                <td>{person.scheduleId === null ? "Chưa có lịch tại ngày này" : scheduleLabel(person.scheduleId, schedules)}</td>
                <td>{person.effectiveFrom ? date(person.effectiveFrom) : "—"}</td>
                <td>{person.effectiveTo ? date(person.effectiveTo) : "—"}</td>
                <td>
                  <button className="text-button" aria-label={"Xem lịch sử " + employeeLabel(person)}
                    onClick={() => show({ person, days: false })}>
                    Xem lịch sử
                  </button>
                  {canSeeDays && (
                    <button className="text-button" aria-label={"Xem lịch " + employeeLabel(person)}
                      onClick={() => show({ person, days: true })}>
                      Xem lịch
                    </button>
                  )}
                </td>
              </tr>
            ))}
          />
          {(page > 0 || data.total > data.size) && (
            <Pagination
              label="Phân trang phân công"
              onPrevious={page > 0 ? () => go(page - 1) : undefined}
              onNext={(page + 1) * data.size < data.total ? () => go(page + 1) : undefined}
            >
              Trang {page + 1} / {Math.max(1, Math.ceil(data.total / data.size))}
            </Pagination>
          )}
        </>
      )}
      <p className="ws-note">
        <strong>Lịch sử phân công. </strong>
        Mỗi nhân viên có tối đa một lịch hiệu lực tại một thời điểm. Khi đổi,
        lịch cũ kết thúc ngay trước ngày lịch mới bắt đầu.
      </p>
      {detail && (
        <section className="panel ws-panel" key={detail.person.employeeId} aria-labelledby="ws-assignment-detail">
          <div className="ws-bar">
            <h2 id="ws-assignment-detail">{employeeLabel(detail.person)}</h2>
            <button className="text-button" onClick={() => show(undefined)}>Đóng chi tiết</button>
          </div>
          {detail.days && canSeeDays
            ? <WorkDays employeeId={detail.person.employeeId} />
            : <AssignmentHistory person={detail.person} schedules={schedules} revision={revision}
                edit={canEdit ? () => setEditor(detail.person) : undefined} />}
        </section>
      )}
      {editor !== undefined && (
        <AssignmentEditor
          people={data?.items ?? []}
          initial={editor ?? undefined}
          schedules={schedules}
          today={data?.businessDate}
          close={() => setEditor(undefined)}
          saved={(person, result) => {
            setEditor(undefined);
            setNotice(result);
            show({ person, days: false });
            reload((n) => n + 1);
          }}
        />
      )}
    </>
  );
}

function ManualAssignment({ person, schedules, canEdit, canSeeDays }: {
  person: EmployeeTarget; schedules?: Schedule[]; canEdit: boolean; canSeeDays: boolean;
}) {
  const [editing, open] = useState(false);
  const [days, showDays] = useState(false);
  const [revision, reload] = useState(0);
  const [notice, setNotice] = useState<Assignment>();
  return (
    <>
      {notice && <AssignmentNotice result={notice} />}
      {canSeeDays && (
        <button className="button button-secondary" onClick={() => showDays(!days)}>
          {days ? "Xem lịch sử phân công" : "Xem lịch nhân viên"}
        </button>
      )}
      {days
        ? <WorkDays employeeId={person.employeeId} />
        : <AssignmentHistory person={person} schedules={schedules} revision={revision}
            edit={canEdit ? () => open(true) : undefined} />}
      {editing && <AssignmentEditor people={[]} initial={person} schedules={schedules}
        close={() => open(false)} saved={(_, result) => {
          open(false);
          setNotice(result);
          reload((n) => n + 1);
        }} />}
    </>
  );
}

function AssignmentNotice({ result }: { result: Assignment }) {
  const pending = result.configurationIssues.some((issue) => issue.blocking && issue.state === "OPEN");
  return (
    <Alert type={pending ? "warning" : "success"}>
      {pending ? "Đã lưu phân công. Cần xử lý phạm vi chu kỳ trước khi chốt công." : "Đã lưu phân công."}
    </Alert>
  );
}

function AssignmentHistory({ person, schedules, revision, edit }: {
  person: EmployeeTarget; schedules?: Schedule[]; revision: number; edit?: () => void;
}) {
  const history = useList<Assignment[]>(
    root + "employees/" + person.employeeId + "/schedule-assignments", revision,
  );
  const rows = history.data?.slice().reverse();
  return (
    <>
      <div className="ws-bar">
        <h3>Lịch sử phân công</h3>
        {rows && edit && <Add click={edit}>{rows.length ? "Đổi lịch" : "Phân công"}</Add>}
      </div>
      {history.state}
      {rows && (
        <>
          <Table label="Bảng lịch sử phân công" empty="Chưa có phân công"
            heads={["Phiên bản lịch", "Hiệu lực từ", "Đến trước", "Lý do"]}
            rows={rows.map((row) => (
              <tr key={row.id}>
                <td>{scheduleLabel(row.scheduleId, schedules)}</td>
                <td>{date(row.effectiveFrom)}</td>
                <td>{date(row.effectiveTo)}</td>
                <td>{row.reason}</td>
              </tr>
            ))}
          />
          {rows.flatMap((row) => row.configurationIssues
            .filter((issue) => issue.blocking && issue.state === "OPEN")
            .map((issue) => <Alert key={issue.id} type="warning">{issue.details}</Alert>))}
          <h3>Lịch sử ghi nhận</h3>
          <Table label="Bảng lịch sử ghi nhận phân công" empty="Chưa có bản ghi phân công"
            heads={["Phiên bản lịch", "Thời điểm ghi", "Tài khoản", "Lý do"]}
            rows={rows.map((row) => (
              <tr key={row.id}>
                <td>{scheduleLabel(row.scheduleId, schedules)}</td>
                <td>{row.createdAt ? timestamp(row.createdAt) : "—"}</td>
                <td>{row.createdById == null ? "—" : "#" + row.createdById}</td>
                <td>{row.reason}</td>
              </tr>
            ))}
          />
        </>
      )}
    </>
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
            <option value={s.id} key={s.id}>{scheduleName(s)}</option>
          ))}
        </select>
      ) : (
        <input type="number" min={1} required name="scheduleId" />
      )}
    </label>
  );
}
