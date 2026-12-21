import { useState, type FormEvent } from "react";
import { Alert, EmptyState, Modal, PageHeader, Pagination, TableScroll } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes } from "../../routes/permissions";
import { days } from "../leave-balances/annualData";
import { useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { employeeLabel, statuses, stepLabels, types, units, type Department, type EmployeeLabel, type ManagementRow } from "./data";
import { Detail } from "./Requests";
import { PersonalDraft } from "./PersonalDraft";
import { useSourceTarget } from "../my-tasks/useSourceTarget";
import "../schedules/schedule.css";
import "../attendance/management.css";
import "./leave.css";

const tabs = { all: "Tất cả đơn", manager: "Chờ quản lý", hr: "Chờ nhân sự", routing: "Vướng định tuyến", cancellation: "Yêu cầu hủy" };
const cards = {
  visible: "Đơn trong phạm vi", pendingManager: "Chờ quản lý", pendingHr: "Chờ nhân sự",
  approved: "Đã duyệt", rejectedOrCancelled: "Đã từ chối / đã hủy",
};
const states = ["DRAFT","PENDING_MANAGER_APPROVAL","PENDING_HR_APPROVAL","APPROVED","REJECTED","CANCELLED"];
type Tab = keyof typeof tabs;
type Refresh = { revision: number; done: (message: string) => void };
type ManagementPage = {
  items: ManagementRow[];
  counts?: Record<keyof typeof cards,number>;
  departments?: Department[];
  nextBeforeId: number | null;
};

export default function Approvals() {
  const { account } = useAuth();
  return <Workspace key={JSON.stringify([account?.accountId,account?.grants])} />;
}

function Workspace() {
  const { can } = useAuth();
  const { params, target, closeTarget } = useSourceTarget();
  const mine = params.get("assigned") === "me";
  const manager = can("leave.approve_manager",nonSelfScopes) || can("leave.reroute",nonSelfScopes);
  const hr = can("leave.approve_hr",nonSelfScopes) || can("leave.reroute",nonSelfScopes);
  const cancellation = can("leave.cancel_approve",nonSelfScopes);
  const available: Tab[] = ["all", ...(manager ? ["manager" as const] : []), ...(hr ? ["hr" as const] : []),
    ...(can("leave.reroute",nonSelfScopes) ? ["routing" as const] : []),
    ...(cancellation ? ["cancellation" as const] : [])];
  const [tab, setTab] = useState<Tab>(() => {
    if (!mine) return "all";
    if (params.get("stage") === "hr" && hr) return "hr";
    return manager ? "manager" : hr ? "hr" : "all";
  });
  const [revision, refresh] = useState(0);
  const [notice, show] = useState("");
  const [creating, open] = useState(false);
  const done = (text: string) => { show(text); refresh((value) => value + 1); };
  return (
    <div className="page ws am lr">
      <PageHeader title="Duyệt nghỉ phép"
        action={can("leave.create_for_others",nonSelfScopes) && (
          <button type="button" className="button button-primary" onClick={() => open(true)}>Tạo đơn nghỉ thay</button>
        )} />
      <nav className="page-tabs page-tabs-filled" aria-label="Duyệt nghỉ phép">
        {available.map((key) => <button type="button" key={key} aria-current={tab === key ? "page" : undefined}
          onClick={() => { show(""); setTab(key); }}>{tabs[key]}</button>)}
      </nav>
      {notice && <Alert type="info" onClose={() => show("")}>{notice}</Alert>}
      <RequestList key={tab} tab={tab} initialMode={mine ? "MINE" : ""} revision={revision} done={done} />
      {mine && target && <Detail key={target.requestId} employee={target.employeeId} id={target.requestId}
        management revision={revision} done={done} close={closeTarget} />}
      {creating && <CreateOnBehalf revision={revision} done={done} close={() => open(false)} />}
    </div>
  );
}

function RequestList({ tab, initialMode, revision, done }: Refresh & { tab: Tab; initialMode: string }) {
  const overview = tab === "all";
  const [query,setQuery] = useState("");
  const [search,setSearch] = useState("");
  const [department,chooseDepartment] = useState<Department>();
  const [mode,setMode] = useState(initialMode);
  const [pages,turn] = useState<number[]>([]);
  const [selected,select] = useState<ManagementRow>();
  const [error,fail] = useState("");
  const [formKey,reset] = useState(0);
  const cursor = pages.at(-1);
  const params = new URLSearchParams(overview ? query : "");
  if (overview) params.set("limit","15");
  else if (tab === "cancellation") params.set("cancellations","true");
  else if (tab !== "routing") params.set("stage",tab.toUpperCase());
  if (tab === "routing") params.set("mode","ROUTING");
  else if (!overview && mode) params.set("mode",mode);
  if (!overview && search) params.set("search",search);
  if (cursor !== undefined) params.set("beforeId",String(cursor));
  const endpoint = overview ? "/api/leave/management-requests" : "/api/leave/approval-queue";
  const { data,state } = useData<ManagementPage>(endpoint + "?" + params,revision);
  const departments = data?.departments ?? [];
  const next = data?.nextBeforeId;

  function apply(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const filters = new URLSearchParams();
    for (const [key,value] of new FormData(event.currentTarget)) if (String(value).trim()) filters.set(key,String(value).trim());
    const from = filters.get("from"), to = filters.get("to");
    if (from && to && from > to) return fail("Ngày kết thúc phải từ ngày bắt đầu trở đi.");
    fail("");
    turn([]);
    setQuery(filters.toString());
  }

  return (
    <>
      {data?.counts && <dl className="management-leave-cards" aria-label="Tổng hợp đơn trong phạm vi">
        {(Object.entries(cards) as [keyof typeof cards,string][]).map(([id,label]) => (
          <div className="panel" key={id}><dt>{label}</dt><dd>{data.counts?.[id].toLocaleString("vi-VN")}</dd></div>
        ))}
      </dl>}
      <section className="panel ws-panel management-leave-requests" aria-label={tabs[tab]}>
        {overview ? (
          <form onSubmit={apply} onReset={() => { setQuery(""); chooseDepartment(undefined); turn([]); fail(""); reset((value) => value+1); }}>
            <div className="management-leave-filters">
              <label>Tìm kiếm<input type="search" name="search" placeholder="Nhân viên hoặc mã đơn" maxLength={150} /></label>
              <fieldset key={formKey} className="personal-leave-dates">
                <legend>Khoảng ngày nghỉ</legend>
                <label>Từ ngày<DateTimeField name="from" /></label>
                <label>Đến ngày<DateTimeField name="to" /></label>
              </fieldset>
              <label>Loại nghỉ<select name="leaveType">
                <option value="">Tất cả loại nghỉ</option>
                {Object.entries(types).map(([id,label]) => <option key={id} value={id}>{label}</option>)}
              </select></label>
              <label>Trạng thái<select name="status">
                <option value="">Tất cả trạng thái</option>
                {states.map((id) => <option key={id} value={id}>{statuses[id]}</option>)}
              </select></label>
              <label>Phòng ban<select name="departmentId" value={department?.id ?? ""}
                onChange={(event) => chooseDepartment(departments.find((option) => option.id === Number(event.target.value)))}>
                <option value="">Tất cả phòng ban</option>
                {department && !departments.some((option) => option.id === department.id) && <option value={department.id}>{department.name}</option>}
                {departments.map((option) => <option key={option.id} value={option.id}>{option.name}</option>)}
              </select></label>
            </div>
            <div className="ws-tools personal-leave-filter-actions">
              <button type="submit" className="button button-secondary">Áp dụng bộ lọc</button>
              <button type="reset" className="text-button">Xóa bộ lọc</button>
            </div>
          </form>
        ) : <form className="ws-tools" onSubmit={(event) => {
          event.preventDefault();
          setSearch(String(new FormData(event.currentTarget).get("search") ?? "").trim());
          turn([]);
        }}>
          {(tab === "routing" || tab === "cancellation") && <label>Tìm kiếm<input type="search" name="search"
            placeholder="Nhân viên hoặc mã đơn" maxLength={150} /></label>}
          {tab !== "routing" && <label>Phân công<select value={mode} onChange={(event) => { setMode(event.target.value); turn([]); }}>
            <option value="">Tất cả</option>
            <option value="MINE">Giao cho tôi</option>
            <option value="BLOCKED">Vướng định tuyến hoặc bị chặn</option>
          </select></label>}
          {(tab === "routing" || tab === "cancellation") && <button type="submit" className="button button-secondary">Tìm kiếm</button>}
          <button type="button" className="button button-secondary" onClick={() => done("Đã tải lại hàng đợi.")}>Tải lại</button>
        </form>}
        {error && <Alert>{error}</Alert>}
        {state}
        {data && (data.items.length ? <TableScroll label={tabs[tab]}>
          <table>
            <thead><tr>{["Mã đơn", "Nhân viên", "Loại nghỉ", "Ngày / ca", "Số ngày", "Trạng thái", "Thao tác"]
              .map((caption) => <th key={caption} scope="col">{caption}</th>)}</tr></thead>
            <tbody>{data.items.map((item) => <tr key={item.step?.workflowId ?? item.request.id}>
              <td className="personal-leave-code"><strong>{item.request.requestCode}</strong>
                {item.cancellation && <small>Yêu cầu hủy · {item.cancellation.requestCode}</small>}</td>
              <td>{employeeLabel(item.employee)}{item.employee.department && <small>{item.employee.department.name}</small>}</td>
              <td>{types[item.request.leaveType] ?? item.request.leaveType}</td>
              <td>{date(item.request.firstDate)}{item.request.firstDate !== item.request.lastDate && " – " + date(item.request.lastDate)}
                <small>{item.units.map((unit) => units[unit] ?? unit).join(", ")}</small></td>
              <td>{days(item.request.requestedDays)}</td>
              <td>{statuses[item.request.status] ?? item.request.status}
                {item.step && <small>{stepLabels[item.step.code] ?? item.step.code} · {item.step.assigned ?
                  "Tài khoản #" + item.step.assigned : item.step.code === "CANCELLATION" ? "Theo quyền duyệt hủy" : "Chưa phân công"}
                  {item.step.blocked && " · Bị chặn"}</small>}
                {item.cancellationStatus && <small>Yêu cầu hủy · {statuses[item.cancellationStatus]}</small>}
                {item.cancellation && <small>{statuses[item.cancellation.status]}</small>}
              </td>
              <td><button type="button" className="text-button" aria-label={"Xem đơn " + item.request.requestCode}
                onClick={() => select(item)}>Chi tiết</button></td>
            </tr>)}</tbody>
          </table>
        </TableScroll> : <EmptyState title="Không có đơn phù hợp" description={overview ? "Thử đổi hoặc xóa bộ lọc." : "Chưa có đơn trong hàng đợi theo lựa chọn hiện tại."} />)}
        {(pages.length > 0 || next != null) && <Pagination label="Phân trang đơn nghỉ"
          onPrevious={pages.length > 0 ? () => turn(pages.slice(0,-1)) : undefined}
          onNext={next != null ? () => turn([...pages,next]) : undefined}>
          Trang {pages.length+1}
        </Pagination>}
        {selected && <Detail employee={selected.employee.id} employeeLabel={employeeLabel(selected.employee)} id={selected.request.id}
          management revision={revision} done={done} close={() => select(undefined)} />}
      </section>
    </>
  );
}

function CreateOnBehalf({ revision,done,close }: Refresh & { close: () => void }) {
  const { account,can } = useAuth();
  const directory = can("employee.view",nonSelfScopes);
  const [search,filter] = useState("");
  const [target,choose] = useState<EmployeeLabel>();
  const [error,fail] = useState("");
  const { data,state } = useData<EmployeeLabel[]>(directory ? "/api/leave/request-targets?search=" + encodeURIComponent(search) : null,revision);
  if (target) return <PersonalDraft employee={target.id} employeeLabel={employeeLabel(target)} management revision={revision}
    close={close} done={done} />;
  return (
    <Modal title="Tạo đơn nghỉ thay" containerClassName="management-leave-dialog" onClose={close}>
      <div className="personal-leave-form">
        <form className="ws-tools" onSubmit={(event) => {
          event.preventDefault();
          const value = String(new FormData(event.currentTarget).get("employee") ?? "").trim();
          if (directory) filter(value);
          else {
            const id = Number(value);
            if (!Number.isSafeInteger(id) || id < 1 || id === account?.employeeId) return fail("Chọn ID nhân viên được phép tạo thay.");
            choose({ id, code:null, name:null, department:null });
          }
        }}>
          <label>{directory ? "Tìm nhân viên" : "ID nhân viên"}
            <input name="employee" type={directory ? "search" : "number"} min={1} maxLength={150} required={!directory} />
          </label>
          <button type="submit" className="button button-secondary">{directory ? "Tìm kiếm" : "Tiếp tục"}</button>
        </form>
        {error && <Alert>{error}</Alert>}
        {state}
        {directory && data && (data.length ? <label>Nhân viên<select aria-label="Nhân viên" defaultValue=""
          onChange={(event) => choose(data.find((person) => person.id === Number(event.target.value)))}>
          <option value="">Chọn nhân viên được phép tạo thay</option>
          {data.map((person) => <option key={person.id} value={person.id}>{employeeLabel(person)}</option>)}
        </select></label> : <EmptyState title="Không tìm thấy nhân viên phù hợp" description="Thử tên hoặc mã nhân viên khác." />)}
        <div className="ws-tools"><button type="button" data-cancel className="button button-secondary" onClick={close}>Hủy</button></div>
      </div>
    </Modal>
  );
}
