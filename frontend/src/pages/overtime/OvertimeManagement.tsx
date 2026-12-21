import { useId, useState, type FormEvent } from "react";
import { Alert, EmptyState, Modal, PageHeader, Pagination, TableScroll } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { useAuth } from "../../context/AuthContext";
import { nonSelfScopes, organizationScope } from "../../routes/permissions";
import { useData } from "../my-attendance/data";
import { date } from "../my-attendance/format";
import { confirmationLabels, overtimeDuration, states, types, type Context, type Row } from "./model";
import { OvertimeStatus } from "./PersonalRequestContent";
import { ManagementDetail, ReviewRequest } from "./ManagementRequest";
import { OvertimeRequestEditor } from "./OvertimeRequestEditor";
import { ConfirmationDesk } from "./ConfirmationDesk";
import { ExceptionDesk } from "./ExceptionDesk";
import { PolicyDesk } from "./PolicyDesk";
import { OutcomeDesk } from "./OutcomeDesk";
import type { ActualTarget } from "./actualModel";
import { useSourceTarget } from "../my-tasks/useSourceTarget";

type Department = { id: number; name: string };
type Employee = { id: number; name: string | null; code: string | null; department?: Department };
type ManagementRow = { employee: Employee; request: Row; canReview: boolean };
type ManagementPage = {
  month: string;
  totals: { requestedSeconds: number; approvedSeconds: number; confirmedSeconds: number; pendingConfirmation: number };
  items: ManagementRow[];
  nextBeforeId: number | null;
  departments: Department[];
  approvalQueueAvailable: boolean;
};
type Notice = { text: string; type: "success" | "warning" };
type Filters = { search: string; month: string; departmentId: string; status: string; confirmation: string; compensation: string };
const api = "/api/overtime/management";
const pageSize = 15;
const overviewUrl = api + "/requests?limit=" + pageSize;
const employeeLabel = (employee: Employee) => [employee.name,employee.code].filter(Boolean).join(" · ") || `Nhân viên #${employee.id}`;
const columns = ["Mã đơn", "Ngày làm thêm", "Đề nghị", "Đã duyệt", "Đã xác nhận", "Trạng thái", "Thao tác"];

export function OvertimeManagement() {
  const { can } = useAuth();
  const viewRequests = can("overtime.view",nonSelfScopes);
  const managePolicy = can("overtime.manage_policy",organizationScope);
  if (viewRequests) return <RequestWorkspace managePolicy={managePolicy} />;
  return <div className="page ot management-ot">
    <PageHeader title="Quản lý tăng ca" description="Quản lý phiên bản chính sách, khung giờ và hạn mức áp dụng." />
    {managePolicy && <PolicyDesk />}
  </div>;
}

function RequestWorkspace({ managePolicy }: { managePolicy: boolean }) {
  const { data,state } = useData<ManagementPage>(overviewUrl);
  return data ? <Workspace initial={data} managePolicy={managePolicy} /> : (
    <div className="page ot"><PageHeader title="Quản lý tăng ca" />{state}</div>
  );
}

type RequestTarget = { requestId: number; employee: Employee };

function Workspace({ initial, managePolicy }: { initial: ManagementPage; managePolicy: boolean }) {
  const { can, account } = useAuth();
  const {params: paramsFromUrl, target, closeTarget} = useSourceTarget();
  const canOpenQueue = initial.approvalQueueAvailable && can("overtime.approve", nonSelfScopes);
  const [selectedTab, switchTab] = useState<"requests" | "approval" | "confirmation" | "exceptions" | "policies" | "outcomes">(() =>
    paramsFromUrl.get("tab") === "approval" && canOpenQueue ? "approval" : "requests");
  const tab = selectedTab === "approval" && !canOpenQueue ? "requests" : selectedTab;
  const queue = tab === "approval";
  const listing = tab === "requests" || queue;
  const monthFromUrl = paramsFromUrl.get("month");
  const [filters, change] = useState<Filters>({
    search:"",month:queue && monthFromUrl && /^\d{4}-(0[1-9]|1[0-2])$/.test(monthFromUrl) ? monthFromUrl : initial.month,
    departmentId:"",status:"",confirmation:"",compensation:"",
  });
  const [pages, turn] = useState<number[]>([]);
  const [revision, refresh] = useState(0);
  const [notice, show] = useState<Notice>();
  const [detail, view] = useState<RequestTarget>();
  const [review, inspect] = useState<RequestTarget>();
  const [creating, create] = useState(false);
  const [actual, openActual] = useState<ActualTarget>();
  const [outcome, openOutcome] = useState<number>();
  const params = new URLSearchParams({ limit:String(pageSize) });
  Object.entries(filters).forEach(([key,value]) => {
    if (value && !(queue && key === "status")) params.set(key,value);
  });
  if (pages.length) params.set("beforeId",String(pages.at(-1)));
  const endpoint = api + (queue ? "/approval-queue?" : "/requests?") + params;
  const useInitial = !queue && revision === 0 && !pages.length &&
    !Object.entries(filters).some(([key,value]) => key === "month" ? value !== initial.month : !!value);
  const result = useData<ManagementPage>(useInitial || !listing ? null : endpoint,revision);
  const data = useInitial ? initial : result.data;

  const filter = (name: keyof Filters,value: string) => {
    change((before) => ({ ...before, [name]:value }));
    turn([]);
  };
  const selectTab = (value: typeof tab) => {
    switchTab(value);
    turn([]);
    view(undefined);
    openActual(undefined);
    openOutcome(undefined);
  };
  const complete = (text: string,type: Notice["type"] = "success") => {
    view(undefined);
    inspect(undefined);
    create(false);
    turn([]);
    show({ text,type });
    refresh((value) => value+1);
  };
  const ctx = (person: Employee): Context => ({
    employee:person.id, management:true, url:"/api/overtime/employees/" + person.id + "/requests",
    done:complete, close:() => view(undefined),
  });
  const linked = queue && target ? { id: target.employeeId, name: null, code: null } : undefined;
  const first = pages.length * pageSize + 1;
  const description = {
    requests:"Theo dõi các đơn tăng ca trong phạm vi được cấp.",
    approval:"Xử lý các đơn tăng ca chờ phê duyệt.",
    confirmation:"Đối soát chấm công và xác nhận thực tế theo từng khoảng.",
    exceptions:"Kiểm tra nguồn và xử lý ngoại lệ trong phạm vi được cấp.",
    policies:"Quản lý phiên bản chính sách, khung giờ và hạn mức áp dụng.",
    outcomes:"Theo dõi phiên hưởng, nguồn kỳ lương, sổ nghỉ bù và chênh lệch.",
  }[tab];
  return (
    <div className="page ot management-ot">
      <PageHeader title="Quản lý tăng ca" description={description} />
      <nav className="management-ot-tabs" aria-label="Quản lý tăng ca">
        <button type="button" aria-current={tab === "requests" && "page"} onClick={() => selectTab("requests")}>Tất cả đơn</button>
        {canOpenQueue &&
          <button type="button" aria-current={queue && "page"} onClick={() => selectTab("approval")}>Hàng đợi phê duyệt</button>}
        <button type="button" aria-current={tab === "confirmation" && "page"} onClick={() => selectTab("confirmation")}>Hàng đợi xác nhận</button>
        <button type="button" aria-current={tab === "exceptions" && "page"} onClick={() => selectTab("exceptions")}>Ngoại lệ</button>
        {managePolicy && <button type="button" aria-current={tab === "policies" && "page"} onClick={() => selectTab("policies")}>Chính sách và khung giờ</button>}
        <button type="button" aria-current={tab === "outcomes" && "page"} onClick={() => selectTab("outcomes")}>Kết quả hưởng</button>
      </nav>
      {notice && <Alert type={notice.type} onClose={() => show(undefined)}>{notice.text}</Alert>}
      {tab === "policies" && managePolicy ? <PolicyDesk /> :
      tab === "outcomes" ? <OutcomeDesk month={filters.month} selected={outcome} select={openOutcome} revision={revision}
        changed={() => refresh((value) => value+1)} /> :
      tab === "exceptions" && !detail ? <ExceptionDesk revision={revision}
        changed={(text) => complete(text)} openRequest={view} /> :
      tab === "confirmation" ? <ConfirmationDesk target={actual} select={openActual} revision={revision}
        changed={() => refresh((value) => value+1)} /> :
      detail ? <ManagementDetail id={detail.requestId} ctx={ctx(detail.employee)} employee={employeeLabel(detail.employee)}
        canEdit={can("overtime.create_for_others",nonSelfScopes) && account?.employeeId !== detail.employee.id}
        outcome={(detailId) => { selectTab("outcomes"); openOutcome(detailId); }}
        review={() => inspect(detail)} actual={(detailId) => {
          selectTab("confirmation");
          openActual({ employeeId:detail.employee.id,requestId:detail.requestId,detailId });
        }} /> : <>
        {data && <dl className="personal-ot-metrics" aria-label="Tổng quan tăng ca">
          <div className="panel"><dt>Giờ đề nghị</dt><dd>{overtimeDuration(data.totals.requestedSeconds)}</dd></div>
          <div className="panel"><dt>Giờ đã duyệt</dt><dd>{overtimeDuration(data.totals.approvedSeconds)}</dd></div>
          <div className="panel"><dt>Thực tế đã xác nhận</dt><dd>{overtimeDuration(data.totals.confirmedSeconds)}</dd></div>
          <div className="panel"><dt>Chờ xác nhận</dt><dd>{data.totals.pendingConfirmation}</dd><small>Khoảng đã duyệt</small></div>
        </dl>}
        <ManagementFilters values={filters} filter={filter} departments={data?.departments ?? initial.departments} queue={queue} />
        {can("overtime.create_for_others",nonSelfScopes) &&
          <div><button type="button" className="button button-primary" onClick={() => create(true)}>Tạo đơn thay</button></div>}
        {result.state}
        {data && (data.items.length ? <div className="panel management-ot-list">
          <TableScroll label={queue ? "Hàng đợi phê duyệt" : "Danh sách đơn tăng ca"}>
            <table>
              <thead><tr>{columns.map((column) => <th scope="col" key={column}>{column}</th>)}</tr></thead>
              <tbody>{data.items.map((item) => {
                const row = item.request;
                return <tr key={row.id}>
                  <td className="personal-ot-code"><strong>{row.requestCode}</strong><small>{employeeLabel(item.employee)}</small></td>
                  <td>{date(row.firstDate)}{row.firstDate !== row.lastDate && <> – {date(row.lastDate)}</>}</td>
                  <td>{overtimeDuration(row.requestedSeconds)}</td><td>{overtimeDuration(row.approvedSeconds)}</td>
                  <td>{overtimeDuration(row.confirmed ? row.confirmedSeconds : null)}
                    {row.confirmed > 0 && row.confirmed < row.details && <small>{row.confirmed}/{row.details} khoảng</small>}</td>
                  <td><OvertimeStatus value={row.status} label={states[row.status]} /></td>
                  <td><div className="personal-ot-row-actions">
                    <button type="button" className="text-button" aria-label={"Xem đơn " + row.requestCode}
                      onClick={() => view({ employee:item.employee,requestId:row.id })}>Chi tiết</button>
                    {item.canReview && <button type="button" className="text-button" aria-label={"Xét duyệt " + row.requestCode}
                      onClick={() => inspect({ employee:item.employee,requestId:row.id })}>Xét duyệt</button>}
                  </div></td>
                </tr>;
              })}</tbody>
            </table>
          </TableScroll>
          <Pagination label="Phân trang quản lý tăng ca" onPrevious={pages.length ? () => turn(pages.slice(0,-1)) : undefined}
            onNext={data.nextBeforeId != null ? () => turn([...pages,data.nextBeforeId!]) : undefined}>
            {first}–{first+data.items.length-1} đơn
          </Pagination>
        </div> : <>
          <EmptyState title={queue ? "Không có đơn chờ bạn phê duyệt" : "Không có đơn tăng ca phù hợp"}
            description="Điều chỉnh bộ lọc để xem các đơn khác." />
          {!!pages.length && <Pagination label="Phân trang quản lý tăng ca" onPrevious={() => turn(pages.slice(0,-1))}>Trang {pages.length+1}</Pagination>}
        </>)}
      </>}
      {review && <ReviewRequest id={review.requestId} ctx={ctx(review.employee)} employee={employeeLabel(review.employee)}
        close={() => inspect(undefined)} blocked={(text) => complete(text,"warning")} />}
      {linked && target && <ReviewRequest key={target.requestId} id={target.requestId} employee={employeeLabel(linked)}
        ctx={{...ctx(linked),done: text => { closeTarget(); complete(text); }}}
        close={closeTarget} blocked={text => { closeTarget(); complete(text,"warning"); }} />}
      {creating && <CreateOnBehalf close={() => create(false)} complete={complete} />}
    </div>
  );
}

function ManagementFilters({ values, departments, queue, filter }: {
  values: Filters; departments: Department[]; queue: boolean; filter: (name: keyof Filters,value: string) => void;
}) {
  const month = useId();
  const submit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    filter("search",String(new FormData(event.currentTarget).get("search") ?? "").trim());
  };
  return (
    <div className="panel management-ot-filters">
      <form onSubmit={submit}>
        <label>Tìm kiếm<input type="search" name="search" maxLength={150} defaultValue={values.search} placeholder="Nhân viên hoặc mã đơn" /></label>
        <button type="submit" className="button button-secondary">Tìm</button>
      </form>
      <div><label htmlFor={month}>Tháng</label>
        <DateTimeField id={month} kind="month" defaultValue={values.month} required onValue={(value) => value && filter("month",value)} /></div>
      <label>Phòng ban<select value={values.departmentId} onChange={(event) => filter("departmentId",event.target.value)}>
        <option value="">Trong phạm vi được xem</option>
        {values.departmentId && !departments.some((department) => String(department.id) === values.departmentId) &&
          <option value={values.departmentId}>Phòng ban đã chọn</option>}
        {departments.map((department) => <option key={department.id} value={department.id}>{department.name}</option>)}
      </select></label>
      {!queue && <FilterOptions label="Trạng thái đơn" options={states} value={values.status} change={(value) => filter("status",value)} />}
      <FilterOptions label="Xác nhận" options={confirmationLabels} value={values.confirmation} change={(value) => filter("confirmation",value)} />
      <FilterOptions label="Hình thức hưởng" options={types} value={values.compensation} change={(value) => filter("compensation",value)} />
    </div>
  );
}

function FilterOptions({ label, options, value, change }: {
  label: string; options: Record<string,string>; value: string; change: (value: string) => void;
}) {
  return <label>{label}<select value={value} onChange={(event) => change(event.target.value)}>
    <option value="">Tất cả</option>
    {Object.entries(options).map(([key,text]) => <option key={key} value={key}>{text}</option>)}
  </select></label>;
}

function CreateOnBehalf({ close, complete }: { close: () => void; complete: (text: string) => void }) {
  const { can } = useAuth();
  const directory = can("employee.view",nonSelfScopes);
  const [search, find] = useState("");
  const [employee, select] = useState<Employee>();
  const { data,state } = useData<Employee[]>(directory ? api + "/request-targets?" + new URLSearchParams({ search }) : null);
  if (employee) return <OvertimeRequestEditor employeeLabel={employeeLabel(employee)}
    ctx={{ employee:employee.id,management:true,url:"/api/overtime/employees/" + employee.id + "/requests",close,done:complete }} />;
  return <Modal title="Tạo đơn tăng ca thay" containerClassName="management-ot-dialog" onClose={close}>
    <div className="personal-ot-detail">
      <form className="management-ot-target" onSubmit={(event) => {
        event.preventDefault();
        const value = String(new FormData(event.currentTarget).get("target") ?? "").trim();
        if (directory) find(value);
        else if (Number.isSafeInteger(+value) && +value > 0) select({ id:+value,name:null,code:null });
      }}>
        {directory ? <label>Tìm nhân viên<input name="target" type="search" maxLength={150} placeholder="Tên hoặc mã nhân viên" /></label> :
          <label>ID nhân viên<input name="target" type="number" min="1" step="1" required /></label>}
        <button type="submit" className="button button-secondary">{directory ? "Tìm" : "Tiếp tục"}</button>
      </form>
      {state}
      {data && (data.length ? <label>Nhân viên
        <select value="" onChange={(event) => select(data.find((person) => person.id === +event.target.value))}>
          <option value="">Chọn nhân viên</option>
          {data.map((person) => <option key={person.id} value={person.id}>{employeeLabel(person)}</option>)}
        </select>
      </label> : <EmptyState title="Không có nhân viên phù hợp" description="Tìm theo tên hoặc mã nhân viên khác." />)}
      <div className="ws-tools personal-ot-footer"><button type="button" data-cancel className="button button-secondary" onClick={close}>Quay lại</button></div>
    </div>
  </Modal>;
}
