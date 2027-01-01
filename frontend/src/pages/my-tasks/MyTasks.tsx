import { useEffect, useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { EmptyState, PageHeader, Pagination, TableScroll } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { canOpenPersonnelTasks, canReadLifecycleTasks, workTaskKinds, kpiTaskKinds } from "../../routes/permissions";
import KpiInbox from "./KpiInbox";
import {readSession} from "../../api/session";
import { LifecycleInbox } from "../lifecycle-tasks/LifecycleTasks";
import { lifecycleSource } from "../lifecycle-tasks/model";
import { formatNumber } from "../../utils/format";
import { timestamp } from "../../utils/localDateTime";
import { MyTasksPage as PersonnelInbox } from "../PersonnelChangesPage";
import { days } from "../leave-balances/annualData";
import { stepLabels, types as leaveTypes } from "../leave-requests/data";
import { useData } from "../my-attendance/data";
import { date, label } from "../my-attendance/format";
import { overtimeDuration } from "../overtime/model";
import { taskDestination, type WorkKind, type WorkPage, type WorkTask } from "./model";
import "./tasks.css";

const titles = { ATTENDANCE: "Đơn bổ sung chấm công", LEAVE: "Đơn nghỉ phép", OVERTIME: "Đơn tăng ca" };
const kindLabels = { ATTENDANCE: "Chấm công", LEAVE: "Nghỉ phép", OVERTIME: "Tăng ca" };
const rowKey = (task: WorkTask) => `${task.kind}:${task.requestId}:${task.step}`;
const readablePerson = (task: WorkTask) => [task.employee.name, task.employee.code].filter(Boolean).join(" · ");

export default function MyTasks() {
  const { account } = useAuth();
  const [params] = useSearchParams();
  const kinds = workTaskKinds(account?.grants);
  const personnel = canOpenPersonnelTasks(account?.grants);
  const lifecycle = canReadLifecycleTasks(account?.grants, true) || canReadLifecycleTasks(account?.grants, false);
  const kpi=kpiTaskKinds(account?.grants);
  const fallback=lifecycleSource(params.get("source"), personnel, kinds.length > 0, lifecycle);
  const source=params.get("source")==="kpi"&&kpi.length?"kpi":fallback??(kpi.length?"kpi":undefined);
  const work = source === "work";
  return <>
    {Number(personnel) + Number(kinds.length > 0) + Number(lifecycle) + Number(kpi.length>0) > 1 && <nav className="page-tabs work-task-switch" aria-label="Nguồn công việc">
      {personnel && <Link to="/my-tasks" aria-current={source === "personnel" ? "page" : undefined}>Biến động nhân sự</Link>}
      {kinds.length > 0 && <Link to="/my-tasks?source=work" aria-current={work ? "page" : undefined}>Công, phép và tăng ca</Link>}
      {lifecycle && <Link to="/my-tasks?source=lifecycle" aria-current={source === "lifecycle" ? "page" : undefined}>Tiếp nhận và bàn giao</Link>}
      {kpi.length>0&&<Link to="/my-tasks?source=kpi" aria-current={source==="kpi"?"page":undefined}>Đánh giá và thưởng KPI</Link>}
    </nav>}
    {source === "kpi" ? <KpiInbox key={JSON.stringify([account?.accountId,account?.grants,account?.version,readSession()?.accessToken])} kinds={kpi}/> : source === "lifecycle" ? <LifecycleInbox /> : work ? <WorkInbox key={JSON.stringify([account?.accountId,account?.grants])} kinds={kinds} /> : <PersonnelInbox />}
  </>;
}

function WorkInbox({ kinds }: { kinds: readonly WorkKind[] }) {
  const [params, setParams] = useSearchParams();
  const kind = kinds.find(value => value === params.get("kind"));
  const filter = params.get("search")?.slice(0, 150).trim() ?? "";
  const pageParam = params.get("page") ?? "0";
  const page = /^\d+$/.test(pageParam) && Number(pageParam) <= 2147483647 ? Number(pageParam) : 0;
  const query = new URLSearchParams({ page: String(page) });
  if (filter) query.set("search", filter);
  if (kind) query.set("kind", kind);
  const [revision, refresh] = useState(0);
  const result = useData<WorkPage>("/api/my-tasks/work?" + query, revision);
  const { data, state } = result;
  const [selection, select] = useState("");
  const preview = data?.items.find(item => rowKey(item) === selection) ?? data?.items[0];

  useEffect(() => {
    const reload = () => { if (!document.hidden) refresh(value => value + 1); };
    window.addEventListener("focus", reload);
    document.addEventListener("visibilitychange", reload);
    const timer = window.setInterval(reload, 30_000);
    return () => {
      window.removeEventListener("focus", reload);
      document.removeEventListener("visibilitychange", reload);
      window.clearInterval(timer);
    };
  }, []);

  function turn(next: number) {
    select("");
    const update = new URLSearchParams(params);
    update.set("page", String(next));
    setParams(update);
  }

  return <div className="page work-inbox">
    <PageHeader title="Công việc của tôi" description="Xem các đơn công, nghỉ phép và tăng ca đang chờ bạn xử lý."
      action={<button type="button" className="button button-secondary" onClick={() => refresh(value => value + 1)}>Làm mới</button>} />
    <dl className="work-inbox-summary">
      <div className="panel"><dt>Chờ tôi xử lý</dt><dd>{data ? formatNumber(data.pendingCount) : "—"}</dd></div>
    </dl>
    <div className="work-inbox-grid">
      <section className="panel work-inbox-list" aria-labelledby="work-inbox-title">
        <h2 id="work-inbox-title">Chờ tôi xử lý</h2>
        <form className="work-inbox-filters" key={query.toString()} onSubmit={event => {
          event.preventDefault();
          const form = new FormData(event.currentTarget);
          const search = String(form.get("search")).trim();
          const selectedKind = String(form.get("kind"));
          const update = new URLSearchParams({ source: "work" });
          if (search) update.set("search", search);
          if (kinds.some(value => value === selectedKind)) update.set("kind", selectedKind);
          select("");
          setParams(update);
        }}>
          <label>Tìm công việc<input name="search" type="search" maxLength={150} defaultValue={filter}
            placeholder="Mã đơn, mã hoặc tên nhân viên" /></label>
          <label>Loại tác vụ<select name="kind" defaultValue={kind ?? ""}>
            <option value="">Tất cả loại</option>
            {kinds.map(value => <option key={value} value={value}>{kindLabels[value]}</option>)}
          </select></label>
          <button className="button button-secondary">Tìm</button>
        </form>
        {state}
        {data && (data.items.length > 0 ? <TableScroll label="Danh sách công việc">
          <table className="work-inbox-table">
            <thead><tr><th scope="col">Đơn / Tác vụ</th><th scope="col">Loại</th><th scope="col">Trạng thái</th></tr></thead>
            <tbody>{data.items.map(task => <tr key={rowKey(task)} data-selected={task === preview}>
              <th scope="row"><button type="button" aria-pressed={task === preview} onClick={() => select(rowKey(task))}>
                {titles[task.kind]}<small>{task.reference}{readablePerson(task) && " · " + readablePerson(task)}</small>
              </button></th>
              <td>{kindLabels[task.kind]}</td><td><span className="work-inbox-status">Chờ xử lý</span></td>
            </tr>)}</tbody>
          </table>
        </TableScroll> : <EmptyState title="Không có công việc phù hợp"
          description="Danh sách chỉ gồm các đơn bạn có thể xử lý theo quyền và bước hiện tại." />)}
        {data && (data.total > data.size || data.page > 0) && (
          <Pagination label="Phân trang công việc" onPrevious={data.page ? () => turn(data.page - 1) : undefined}
            onNext={(data.page + 1) * data.size < data.total ? () => turn(data.page + 1) : undefined}>
            Trang {data.page + 1} · {formatNumber(data.total)} tác vụ
          </Pagination>
        )}
      </section>
      {preview && data && <TaskPreview task={preview} timezone={data.timezone} />}
    </div>
  </div>;
}

function TaskPreview({ task, timezone }: { task: WorkTask; timezone: string }) {
  const range = task.lastDate && task.lastDate !== task.firstDate
    ? date(task.firstDate) + " – " + date(task.lastDate) : date(task.firstDate);
  return <section className="panel work-inbox-preview" aria-labelledby="work-preview-title">
    <h2 id="work-preview-title">Xem trước tác vụ</h2>
    <h3>{titles[task.kind]}</h3>
    <p>{task.reference}</p>
    <span className="work-inbox-status">Chờ xử lý</span>
    <dl>
      {readablePerson(task) && <div><dt>Nhân viên</dt><dd>{readablePerson(task)}</dd></div>}
      <div><dt>{task.kind === "ATTENDANCE" ? "Ngày công" : "Ngày đề nghị"}</dt><dd>{range}</dd></div>
      {task.kind === "ATTENDANCE" && task.detail && <div><dt>Lượt thiếu</dt><dd>{label(task.detail)}</dd></div>}
      {task.kind === "LEAVE" && task.detail && <div><dt>Loại nghỉ</dt><dd>{leaveTypes[task.detail] ?? "Nghỉ phép"}</dd></div>}
      {task.kind === "LEAVE" && task.amount != null && <div><dt>Số ngày nghỉ</dt><dd>{days(task.amount)}</dd></div>}
      {task.kind === "OVERTIME" && task.amount != null && <div><dt>Thời lượng đề nghị</dt><dd>{overtimeDuration(task.amount)}</dd></div>}
      {task.submittedAt && <div><dt>Thời điểm gửi</dt><dd>{timestamp(task.submittedAt, timezone)}</dd></div>}
      <div><dt>Bước hiện tại</dt><dd>{task.kind === "LEAVE" ? stepLabels[task.step] ?? "Duyệt nghỉ phép" : "Xét duyệt đơn"}</dd></div>
    </dl>
    <Link className="button button-primary" to={taskDestination(task)}>Mở chi tiết đơn</Link>
  </section>;
}
