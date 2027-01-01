import { useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { lifecycleTasks, type CaseKind, type CaseOptions, type LifecycleCase, type LifecycleTask,
  type TaskAction, type TaskAssignee, type TaskDetail, type TaskPage, type TaskState } from "../../api/lifecycleTasks";
import { ApiRequestError, errorMessage } from "../../api/client";
import { Alert, EmptyState, Modal, PageHeader, Pagination, TableScroll } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { canReadLifecycleTasks } from "../../routes/permissions";
import { formatDate, formatUtc, formatNumber } from "../../utils/format";
import { useData } from "../my-attendance/data";
import { caseKinds, eventNames, isTaskId, taskActions, taskStates } from "./model";
import "./lifecycle-tasks.css";

export function LifecycleCasePanel({ employeeId, kind, resignationId }: { employeeId: string; kind: CaseKind; resignationId?: string }) {
  const { account } = useAuth();
  if (!canReadLifecycleTasks(account?.grants, false)) return null;
  return <CasePanel key={JSON.stringify([account?.accountId, account?.grants, employeeId, resignationId])}
    employeeId={employeeId} kind={kind} resignationId={resignationId} />;
}

function CasePanel({ employeeId, kind, resignationId }: { employeeId: string; kind: CaseKind; resignationId?: string }) {
  const [revision, refresh] = useState(0);
  const query = new URLSearchParams({ employeeId, kind });
  if (resignationId) query.set("resignationId", resignationId);
  const { data, state } = useData<CaseOptions>("/api/lifecycle-cases?" + query, revision);
  const [dialog, setDialog] = useState<"create" | "complete" | "task" | undefined>();
  const [selected, select] = useState<string>();
  const [editing, edit] = useState<LifecycleTask>();
  const [conflict, setConflict] = useState(false);
  const saved = () => { setDialog(undefined); edit(undefined); refresh(v => v + 1); };
  const record = data?.items[0];
  return <section className="panel lifecycle-panel" aria-label={`Checklist ${caseKinds[kind].toLowerCase()}`}>
    <h2>Checklist {caseKinds[kind].toLowerCase()}</h2>
    <p>Checklist theo dõi công việc riêng; không thay đổi trạng thái nhân viên, tài khoản hoặc đơn nghỉ việc.</p>
    {state}
    {conflict && <Alert type="warning">Dữ liệu đã thay đổi. Đóng biểu mẫu và tải lại trước khi tiếp tục.
      <button className="button button-secondary" onClick={() => { setDialog(undefined); setConflict(false); refresh(v => v + 1); }}>Tải lại checklist</button>
    </Alert>}
    {data && !record && <EmptyState title="Chưa có checklist" description="Chưa ghi nhận nhiệm vụ tiếp nhận hoặc bàn giao cho hồ sơ này." />}
    {data?.canCreate && <button className="button button-primary" onClick={() => setDialog("create")}>Tạo checklist</button>}
    {record && <>
      <p>Checklist #{record.id} · {record.status === "OPEN" ? "Đang mở" : "Đã hoàn tất"}</p>
      <div className="lifecycle-actions">
        {record.actions.includes("create-task") && <button className="button button-primary" onClick={() => { edit(undefined); setDialog("task"); }}>Thêm nhiệm vụ</button>}
        {record.actions.includes("complete-case") && <button className="button button-secondary" onClick={() => setDialog("complete")}>Hoàn tất checklist</button>}
      </div>
      {record.tasks.length ? <TaskTable items={record.tasks} selected={selected} select={select} /> :
        <EmptyState title="Chưa có nhiệm vụ" description="Thêm nhiệm vụ và giao cho người có quyền thực hiện." />}
      {selected && record.tasks.some(t => t.id === selected) && <TaskPreview key={`${selected}:${revision}`} id={selected} own={false}
        onSaved={() => refresh(v => v + 1)} onEdit={task => { edit(task); setDialog("task"); }} />}
    </>}
    {dialog === "create" && <Decision title="Tạo checklist" onClose={() => setDialog(undefined)} onSaved={saved}
      execute={reason => lifecycleTasks.createCase(employeeId, kind, resignationId, reason)} onStale={() => setConflict(true)} />}
    {dialog === "complete" && record && <Decision title="Hoàn tất checklist" onClose={() => setDialog(undefined)} onSaved={saved}
      execute={reason => lifecycleTasks.completeCase(record, reason)} onStale={() => setConflict(true)} />}
    {dialog === "task" && record && <TaskEditor key={editing?.id ?? "new"} record={record} task={editing} onClose={() => setDialog(undefined)}
      onSaved={saved} onStale={() => setConflict(true)} />}
  </section>;
}

export function LifecycleInbox() {
  const { account } = useAuth();
  const [params, setParams] = useSearchParams();
  const managed = canReadLifecycleTasks(account?.grants, false);
  const self = canReadLifecycleTasks(account?.grants, true);
  const own = self && (!managed || params.get("range") !== "managed");
  if (!managed && !self) return <Alert>Bạn không có quyền xem nhiệm vụ tiếp nhận hoặc bàn giao.</Alert>;
  return <Inbox key={JSON.stringify([account?.accountId, account?.grants, own])} own={own} rangeControl={managed && self ?
    <label>Phạm vi<select value={own ? "self" : "managed"} onChange={e => { const next = new URLSearchParams(params); next.set("range", e.target.value); next.delete("page"); setParams(next); }}>
      <option value="self">Được giao cho tôi</option><option value="managed">Trong phạm vi quản lý</option>
    </select></label> : null} />;
}

function Inbox({ own, rangeControl }: { own: boolean; rangeControl: React.ReactNode }) {
  const [params, setParams] = useSearchParams();
  const [revision, refresh] = useState(0);
  const [selected, select] = useState<string>(isTaskId(params.get("task")) ? params.get("task")! : "");
  const rawPage = Number(params.get("page") ?? 0), page = Number.isInteger(rawPage) && rawPage >= 0 && rawPage < 1000000 ? rawPage : 0;
  const search = params.get("search")?.slice(0, 150) ?? "";
  const status = Object.hasOwn(taskStates, params.get("status") ?? "") ? params.get("status") as TaskState : "";
  const query = new URLSearchParams({ search, page: String(page), size: "20" });
  if (status) query.set("status", status);
  const { data, state } = useData<TaskPage>(`/api/lifecycle-tasks${own ? "/me" : ""}?${query}`, revision);
  function filter(key: string, value: string) { const next = new URLSearchParams(params); next.set(key, value); next.delete("page"); setParams(next); select(""); }
  const current = data?.items.find(t => t.id === selected) ?? data?.items[0];
  function turn(value: number) { const next = new URLSearchParams(params); next.set("page", String(value)); setParams(next); select(""); }
  return <div className="page lifecycle-page">
    <PageHeader title="Nhiệm vụ tiếp nhận và bàn giao" description={own ? "Những công việc được giao cho bạn." : "Những công việc trong phạm vi được cấp."} />
    {data && <div className="stats-grid">
      {[["Chờ xử lý", data.pending], ["Quá hạn", data.overdue], ["Đã xác minh hoặc miễn", data.completed], ["Tổng sau lọc", data.total]].map(([name, count]) =>
        <div className="stat-card" key={String(name)}><span>{name}</span><strong>{formatNumber(Number(count))}</strong></div>)}
    </div>}
    <div className="panel lifecycle-filters">
      <label>Tìm nhiệm vụ<input type="search" value={search} maxLength={150} onChange={e => filter("search", e.target.value)} /></label>
      <label>Trạng thái<select value={status} onChange={e => filter("status", e.target.value)}><option value="">Tất cả trạng thái</option>
        {Object.entries(taskStates).map(([key, value]) => <option key={key} value={key}>{value}</option>)}</select></label>
      {rangeControl}<button className="button button-secondary" onClick={() => refresh(v => v + 1)}>Tải lại</button>
    </div>
    {state}
    {data && <div className="lifecycle-inbox-layout"><section className="panel">{data.items.length ? <TaskTable items={data.items} selected={current?.id} select={select} />
      : <EmptyState title="Không có nhiệm vụ phù hợp" description="Thử thay đổi bộ lọc hoặc tải lại danh sách." />}
      <Pagination onPrevious={data.page ? () => turn(data.page - 1) : undefined}
        onNext={(data.page + 1) * data.size < data.total ? () => turn(data.page + 1) : undefined}>
        Trang {formatNumber(data.page + 1)} · {formatNumber(data.total)} nhiệm vụ
      </Pagination>
    </section>{current && <TaskPreview key={`${current.id}:${revision}:${current.version}`} id={current.id} own={own} onSaved={() => refresh(v => v + 1)} />}</div>}
  </div>;
}

function TaskTable({ items, selected, select }: { items: LifecycleTask[]; selected?: string; select: (id: string) => void }) {
  return <TableScroll label="Danh sách nhiệm vụ tiếp nhận và bàn giao"><table className="data-table"><thead><tr><th>Nhiệm vụ</th><th>Loại</th><th>Trạng thái</th><th>Hạn hoàn thành</th><th>Yêu cầu</th></tr></thead>
    <tbody>{items.map(task => <tr key={task.id} data-selected={task.id === selected}>
      <th scope="row"><button className="text-button" aria-pressed={task.id === selected} onClick={() => select(task.id)}>{task.title}</button>
        {task.employeeName && <small>{task.employeeName} · {task.employeeCode}</small>}</th>
      <td>{caseKinds[task.kind]}</td><td>{taskStates[task.status]}</td><td>{task.dueDate ? formatDate(task.dueDate) : "Chưa đặt hạn"}{task.overdue && <strong> · Quá hạn</strong>}</td>
      <td>{task.mandatory ? "Bắt buộc" : "Tùy chọn"}</td></tr>)}</tbody></table></TableScroll>;
}

function TaskPreview({ id, own, onSaved, onEdit }: { id: string; own: boolean; onSaved: () => void; onEdit?: (task: LifecycleTask) => void }) {
  const { data, state } = useData<TaskDetail>(`/api/lifecycle-tasks/${own ? "me/" : ""}${id}`, 0);
  const [action, setAction] = useState<Exclude<TaskAction, "edit">>();
  const [invalidated, invalidate] = useState(false);
  const task = data?.task;
  return <section className="panel lifecycle-preview" aria-label="Chi tiết nhiệm vụ">
    {state}
    {task && <><h3>{task.title}</h3><p>{task.description}</p>
      <p>{taskStates[task.status]} · {task.mandatory ? "Bắt buộc" : "Tùy chọn"}</p>
      {task.assigneeName && <p>Người thực hiện: {task.assigneeName}</p>}
      {task.result && <div className="lifecycle-result"><h4>Kết quả thực hiện</h4><p>{task.result}</p></div>}
      {!own && task.employeeId && <Link to={`/employees/${task.employeeId}`}>Mở hồ sơ nhân viên</Link>}
      {!own && task.resignationId && <p><Link to={`/resignations/${task.resignationId}`}>Mở đơn nghỉ việc và checklist bàn giao</Link></p>}
      {!onEdit && task.actions.includes("edit") && <p>Chỉnh sửa nội dung trong checklist tại hồ sơ nhân viên hoặc đơn nghỉ việc.</p>}
      <div className="lifecycle-actions">{!invalidated && task.actions.map(item => item === "edit" ?
        onEdit && <button key={item} className="button button-secondary" onClick={() => onEdit(task)}>{taskActions[item]}</button> :
        <button key={item} className="button button-secondary" onClick={() => setAction(item)}>{taskActions[item]}</button>)}</div>
      {invalidated && <Alert type="warning">Dữ liệu đã thay đổi. Tải lại trước khi tiếp tục.<button className="button button-secondary" onClick={onSaved}>Tải lại</button></Alert>}
      <h4>Lịch sử nhiệm vụ</h4><ol>{data.history.map(event => <li key={event.id}>
        {eventNames[event.action] ?? event.action} · {formatUtc(event.occurredAt)} UTC
        {event.actorId && ` · Tài khoản #${event.actorId}`}{event.reason && <p>{event.reason}</p>}
        {event.previousAssigneeId && event.previousAssigneeId !== event.assigneeId && <p>Giao lại từ #{event.previousAssigneeId} sang #{event.assigneeId}</p>}
        {event.result && <p>Kết quả: {event.result}</p>}
      </li>)}</ol>
      {action && <Decision title={taskActions[action]} task={task} action={action} onClose={() => setAction(undefined)}
        onSaved={() => { setAction(undefined); onSaved(); }} onStale={() => invalidate(true)}
        execute={(reason, result, assignee) => lifecycleTasks.command(task, action, reason, result, assignee)} />}
    </>}
  </section>;
}

function AssigneeField({ caseId, value, onChange }: { caseId: string; value: string; onChange: (id: string) => void }) {
  const [search, setSearch] = useState("");
  const { data, state, failed } = useData<TaskAssignee[]>(`/api/lifecycle-cases/${caseId}/assignees?search=${encodeURIComponent(search)}`, 0);
  return <><label>Tìm người thực hiện<input type="search" maxLength={150} value={search} onChange={e => setSearch(e.target.value)} /></label>
    {state}
    <label>Người thực hiện<select name="assigneeId" required disabled={!data || failed} value={value} onChange={e => onChange(e.target.value)}>
      <option value="">Chọn người đủ quyền</option>{value && !data?.some(p => p.accountId === value) && <option value={value}>Tài khoản #{value} — chọn lại nếu không còn hợp lệ</option>}
      {data?.map(p => <option key={p.accountId} value={p.accountId}>{p.name} · {p.code}</option>)}</select></label></>;
}

function Decision({ title, execute, onClose, onSaved, onStale, task, action }: {
  title: string; execute: (reason: string, result?: string, assignee?: string) => Promise<unknown>;
  onClose: () => void; onSaved: () => void; onStale: () => void; task?: LifecycleTask; action?: TaskAction;
}) {
  const [reason, setReason] = useState(""); const [result, setResult] = useState(task?.result ?? "");
  const [assignee, setAssignee] = useState(""); const [confirmed, confirm] = useState(false);
  const [busy, setBusy] = useState(false); const [error, setError] = useState(""); const [stale, setStale] = useState(false);
  const needsResult = action === "progress" || action === "complete";
  return <Modal title={title} onClose={() => { if (!busy) onClose(); }}><form className="modal-form lifecycle-form" onSubmit={async e => {
    e.preventDefault(); if (busy || stale || !confirmed || !reason.trim()) return;
    setBusy(true); setError("");
    try { await execute(reason.trim(), needsResult ? result.trim() : undefined, action === "assign" ? assignee : undefined); onSaved(); }
    catch (cause) { setError(errorMessage(cause)); if (cause instanceof ApiRequestError && [403, 409].includes(cause.status)) { setStale(true); onStale(); } } finally { setBusy(false); }
  }}>
    {action === "cancel" && task?.mandatory && <Alert type="warning">Nhiệm vụ bắt buộc đã hủy không được tính là đáp ứng. Checklist sẽ chưa đủ điều kiện hoàn tất; nhiệm vụ đã hủy không được mở lại.</Alert>}
    {needsResult && <label>Kết quả thực hiện<textarea name="result" required maxLength={2000} value={result} onChange={e => setResult(e.target.value)} /></label>}
    {action === "assign" && task?.caseId && <AssigneeField caseId={task.caseId} value={assignee} onChange={setAssignee} />}
    <label>Lý do<textarea name="reason" required maxLength={2000} value={reason} onChange={e => setReason(e.target.value)} /></label>
    <label className="checkbox-field"><input name="confirmed" type="checkbox" required checked={confirmed} onChange={e => confirm(e.target.checked)} />Tôi xác nhận thao tác và nội dung đã nhập.</label>
    {error && <Alert>{error}</Alert>}
    <div className="modal-actions"><button type="button" className="button button-secondary" disabled={busy} onClick={onClose}>Đóng</button>
      <button type="submit" className="button button-primary" disabled={busy || stale || !confirmed}>{busy ? "Đang lưu…" : title}</button></div>
  </form></Modal>;
}

function TaskEditor({ record, task, onClose, onSaved, onStale }: { record: LifecycleCase; task?: LifecycleTask;
  onClose: () => void; onSaved: () => void; onStale: () => void }) {
  const [title, setTitle] = useState(task?.title ?? ""); const [description, describe] = useState(task?.description ?? "");
  const [assignee, assign] = useState(task?.assigneeId ?? ""); const [dueDate, setDueDate] = useState(task?.dueDate ?? "");
  const [mandatory, requireTask] = useState(task?.mandatory ?? false); const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false); const [error, setError] = useState(""); const [stale, setStale] = useState(false);
  return <Modal title={task ? "Chỉnh sửa nhiệm vụ" : "Thêm nhiệm vụ"} onClose={() => { if (!busy) onClose(); }}>
    <form className="modal-form lifecycle-form" onSubmit={async e => { e.preventDefault(); if (busy || stale || !title.trim() || !reason.trim()) return;
      setBusy(true); setError(""); try { await lifecycleTasks.save(record, task, { title: title.trim(), description, assigneeId: assignee,
        dueDate: dueDate || null, mandatory: task?.mandatory === true || mandatory, reason: reason.trim() }); onSaved(); }
      catch (cause) { setError(errorMessage(cause)); if (cause instanceof ApiRequestError && [403, 409].includes(cause.status)) { setStale(true); onStale(); } } finally { setBusy(false); }
    }}>
      <label>Tiêu đề<input name="title" required maxLength={150} value={title} onChange={e => setTitle(e.target.value)} /></label>
      <label>Mô tả<textarea name="description" maxLength={2000} value={description} onChange={e => describe(e.target.value)} /></label>
      <AssigneeField caseId={record.id} value={assignee} onChange={assign} />
      <label>Hạn hoàn thành<input name="dueDate" type="date" value={dueDate} onChange={e => setDueDate(e.target.value)} /></label>
      <label className="checkbox-field"><input name="mandatory" type="checkbox" checked={mandatory} disabled={task?.mandatory === true}
        aria-describedby={task?.mandatory ? "mandatory-rule" : undefined} onChange={e => requireTask(e.target.checked)} />Nhiệm vụ bắt buộc</label>
      {task?.mandatory && <p id="mandatory-rule">Nhiệm vụ đã bắt buộc không thể chuyển thành tùy chọn. Nếu cần miễn, hãy dùng thao tác Miễn nhiệm vụ theo đúng quyền.</p>}
      <label>Lý do<textarea name="reason" required maxLength={2000} value={reason} onChange={e => setReason(e.target.value)} /></label>
      {error && <Alert>{error}</Alert>}<div className="modal-actions"><button type="button" className="button button-secondary" disabled={busy} onClick={onClose}>Đóng</button>
        <button className="button button-primary" disabled={busy || stale || !assignee}>{busy ? "Đang lưu…" : "Lưu nhiệm vụ"}</button></div>
    </form>
  </Modal>;
}
