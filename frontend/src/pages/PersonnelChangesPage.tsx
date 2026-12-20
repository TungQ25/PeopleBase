import { useAuth } from "../context/AuthContext";
import { hasGrant, nonSelfScopes } from "../routes/permissions";
import { useCallback, useEffect, useState } from "react";
import { ChangeWorkflow } from "../components/ChangeWorkflow";
import { ResignationTasks } from "./ResignationPage";
import { InactiveTasks } from "./TemporaryInactivePage";
import type { ApplicationStatus, InboxItem } from "../api/personnelChanges";
import { Link, useNavigate, useParams, useSearchParams } from "react-router-dom";
import { ApiRequestError, errorMessage } from "../api/client";
import { personnelApi, type Detail, type Kind, type ChangeStatus } from "../api/personnelChanges";
import { Alert, EmptyState, LoadingState, Modal, PageHeader } from "../components/Common";
import { ChangeDraft } from "../components/ChangeDraft";
import { approvalStep, levels } from "../locale/labels";
import { vi } from "../locale/vi";
import { formatDate, formatDateTime, formatNumber } from "../utils/format";
import "./PersonnelChanges.css";

const base = "/personnel-changes";
const kinds: Record<Kind,string> = {
  TEAM_TRANSFER: "Chuyển nhóm", DEPARTMENT_TRANSFER: "Chuyển phòng ban", PROMOTION: "Thăng cấp",
  DEMOTION: "Giáng cấp", COMBINED: "Thay đổi kết hợp", MANAGER_ASSIGNMENT: "Phân công quản lý",
};
const statuses: Record<ChangeStatus,string> = {
  DRAFT: "Bản nháp", PENDING: "Chờ duyệt", APPROVED: "Đã duyệt", APPLIED: "Đã áp dụng",
  CANCELLED: "Đã hủy", REJECTED: "Từ chối",
};
const steps: Record<string,string> = { ...statuses, WAITING: "Chưa đến bước", APPROVE: "Đồng ý", REJECT: "Từ chối" };
const issues: Record<string,string> = {
  SOURCE_CHANGED: "Phân công nguồn đã thay đổi", DATE_PASSED: "Ngày đề xuất đã qua",
  AUTHORITY_CHANGED: "Người duyệt không còn đủ thẩm quyền", ROUTE_CHANGED: "Tuyến duyệt đã thay đổi",
  INVALID_PLAN: "Kế hoạch không còn hợp lệ",
  SAME_DAY: "Phân công nguồn bắt đầu đúng ngày áp dụng",
  DESTINATION_INACTIVE: "Đơn vị đích không còn hợp lệ",
  FUTURE_ASSIGNMENT: "Đã có phân công trong tương lai",
  APPOINTMENT_CONFLICT: "Nhiệm kỳ quản lý xung đột với phân công mới",
  HR_BINDING: "Không thể kết thúc đồng thời nhiệm kỳ và quyền Trưởng phòng Nhân sự",
  HR_CONFIRMATION_REQUIRED: "Thiếu xác nhận kết thúc nhiệm kỳ và vai trò Trưởng phòng Nhân sự",
  APPROVAL_EVIDENCE: "Không đủ bằng chứng phê duyệt",
  RESERVED: "Có kế hoạch khác đã duyệt chưa áp dụng",
};
const label = vi.navigation.personnelChanges;
const back = <Link className="text-button" to={base}>← Danh sách đề xuất</Link>;

function useResource<T>(load: (key: string) => Promise<T>, key: string, enabled = true) {
  const [attempt, setAttempt] = useState(0);
  const [result, setResult] = useState<{ key: string; attempt: number; data?: T; error?: unknown }>();
  useEffect(() => {
    let active = true;
    if (!enabled) return;
    load(key).then(data => { if (active) setResult({key, attempt, data}); },
      error => { if (active) setResult({key, attempt, error}); });
    return () => { active = false; };
  }, [attempt, key, load, enabled]);
  const current = result?.key === key && result.attempt === attempt ? result : undefined;
  const retry = useCallback(() => setAttempt(value => value + 1), []);
  const error = current?.error;
  const state = !current ? <LoadingState /> : error ? <Alert>
    {error instanceof ApiRequestError && error.status === 403 ? "Bạn không có quyền xem dữ liệu này." : errorMessage(error)}
    {" "}<button type="button" className="text-button" onClick={retry}>Thử lại</button>
  </Alert> : null;
  return {data: enabled ? current?.data : undefined, state: enabled ? state : null, retry, attempt};
}

function Overview() {
  const [params, setParams] = useSearchParams();
  const [creating, setCreating] = useState(false);
  const navigate = useNavigate();
  const {data,state} = useResource(personnelApi.directory, params.toString());
  const page = (index: number) => { const next = new URLSearchParams(params); next.set("page",String(index)); setParams(next); };
  return <>
    <PageHeader title={label} description="Theo dõi đề xuất thay đổi đơn vị và cấp quản lý."
      action={data?.canCreate && <button className="button button-primary" onClick={() => setCreating(true)}>Tạo đề xuất</button>} />
    {data && <div className="pc-summary">
      {([["Tổng đề xuất", data.counts.total],["Chờ duyệt",data.counts.pending],["Đã duyệt, chờ áp dụng",data.counts.approved],
        ["Đã áp dụng",data.counts.applied]] as const).map(([title,value]) =>
        <section className="panel" key={title}><span>{title}</span><strong>{formatNumber(value)}</strong></section>)}
    </div>}
    <section className="panel pc-list">
      <form key={params.toString()} className="pc-filters" onSubmit={e => {
        e.preventDefault();
        const next = new URLSearchParams();
        new FormData(e.currentTarget).forEach((value, key) => { if (String(value).trim()) next.set(key,String(value).trim()); });
        setParams(next);
      }}>
        <label>Tìm kiếm<input name="search" maxLength={150} placeholder="Tên hoặc mã" defaultValue={params.get("search") ?? ""}/></label>
        <label>Loại thay đổi<select name="kind" defaultValue={params.get("kind") ?? ""}><option value="">Tất cả</option>
          {Object.entries(kinds).map(([key,name]) => <option key={key} value={key}>{name}</option>)}</select></label>
        <label>Trạng thái<select name="status" defaultValue={params.get("status") ?? ""}><option value="">Tất cả</option>
          {Object.entries(statuses).map(([key,name]) => <option key={key} value={key}>{name}</option>)}</select></label>
        <label>Hiệu lực từ<input name="from" type="date" defaultValue={params.get("from") ?? ""}/></label>
        <label>Đến ngày<input name="to" type="date" defaultValue={params.get("to") ?? ""}/></label>
        <div className="row-actions"><button className="button button-primary">Lọc</button>
          <button type="reset" className="button button-secondary" onClick={() => setParams({})}>Đặt lại</button></div>
      </form>
      {state}
      {data && (data.items.length ? <div className="table-wrap"><table className="employee-table"><thead><tr>
        <th>Nhân viên</th><th>Đề xuất</th><th>Trạng thái</th><th>Hiệu lực</th><th>Thao tác</th>
      </tr></thead><tbody>{data.items.map(item => <tr key={item.id}>
        <td><strong>{item.employee.fullName}</strong><small>{item.employee.employeeCode}</small></td>
        <td><Link to={base + "/" + item.id}>{kinds[item.kind]}</Link><small>{item.code}</small></td>
        <td><span className={"pc-status pc-" + item.status}>{statuses[item.status]}</span>
          {item.blocked && <small className="field-error">Đang bị chặn</small>}</td>
        <td><span className="pc-mobile">Hiệu lực · </span>{formatDate(item.effectiveDate ?? item.proposedEffectiveDate)}{!item.effectiveDate && <small>Đề xuất</small>}</td>
        <td><Link to={base + "/history/" + item.employee.employeeId}>Lịch sử phân công</Link></td>
      </tr>)}</tbody></table></div> :
        <EmptyState icon="transfer" title="Không có đề xuất phù hợp" description="Chưa có dữ liệu trong phạm vi và bộ lọc hiện tại." />)}
      {data && <div className="pc-pagination"><span>{formatNumber(data.counts.total)} kết quả · Trang {data.page+1}</span>
        <button className="button button-secondary" disabled={!data.page} onClick={() => page(data.page-1)}>Trước</button>
        <button className="button button-secondary" disabled={(data.page+1)*data.size>=data.counts.total} onClick={() => page(data.page+1)}>Sau</button></div>}
    </section>
    {creating && data?.canCreate && <ChangeDraft close={() => setCreating(false)} saved={value => navigate(base + "/" + value.entry.id)}/>}
  </>;
}

function Comparison({value}: {value: Detail}) {
  const {source,current,proposed} = value;
  return <section className="panel"><h2>So sánh phân công</h2><div className="table-wrap"><table className="employee-table">
    <thead><tr><th>Thông tin</th><th>Nguồn khi lập</th><th>Hiện tại</th><th>Đề xuất</th></tr></thead>
    <tbody>{([["department","Phòng ban"],["team","Nhóm"],["level","Cấp quản lý"],["position","Chức danh"]] as const)
      .map(([field,name]) => <tr key={field}><th>{name}</th>{[source,current,proposed].map((a,i) =>
        <td key={i}>{a ? (field === "level" ? levels[a.level] : a[field] || "—") : "Không có phân công"}</td>)}</tr>)}</tbody>
  </table></div><p>Đề xuất chưa áp dụng không làm thay đổi phân công thực tế, chức danh, vai trò hoặc lương.</p></section>;
}

const applicationLabels: Record<ApplicationStatus["state"], string> = {
  SCHEDULED: "Chưa đến ngày áp dụng", DUE: "Đến ngày áp dụng", DATE_PASSED: "Đã quá ngày áp dụng",
  BLOCKED: "Đang bị chặn", APPLIED: "Đã áp dụng",
};

function ApplicationActions({detail, status, reload}: {detail: Detail; status: ApplicationStatus; reload: () => void}) {
  const [open,setOpen] = useState(false);
  const [reason,setReason] = useState("");
  const [endHead,setEndHead] = useState(false);
  const [busy,setBusy] = useState(false);
  const [error,setError] = useState<unknown>();
  if (!status.canApply && !status.canRetry && !status.canRecover) return null;
  const action = status.canRecover ? "recover" : "apply";
  const title = status.canRecover ? "Hủy kế hoạch đã duyệt" : status.canRetry ? "Thử áp dụng lại" : "Áp dụng thay đổi";
  const disabled = busy || !!error || !reason.trim() || (status.confirmHrManagerEnd && !endHead);
  async function send() {
    if (disabled) return;
    setBusy(true);
    try {
      await personnelApi.execute(detail.entry.id,action,status.version,reason.trim(),status.confirmHrManagerEnd ? endHead : undefined);
      reload();
    } catch (failure) { setError(failure); setBusy(false); }
  }
  function close() {
    if (busy) return;
    if (error) { reload(); return; }
    setReason(""); setEndHead(false); setOpen(false);
  }
  return <div className="row-actions">
    <button type="button" className="button button-primary" data-command={status.canRetry ? "retry" : action}
      onClick={() => setOpen(true)}>{title}</button>
    {open && <Modal title={title} description={detail.entry.code} onClose={close}>
      <form className="pc-form pc-confirm" onSubmit={e=>{e.preventDefault(); void send();}}>
        <fieldset disabled={busy || !!error}>
          <div className="pc-source"><strong>{detail.entry.employee.fullName} · {detail.entry.employee.employeeCode}</strong>
            <p>Ngày hiệu lực · {formatDate(detail.entry.effectiveDate)}</p>
            <p>{detail.proposed.department} · {detail.proposed.team} · {levels[detail.proposed.level]}</p>
          </div>
          <p>{status.canRecover ? "Lịch sử duyệt được giữ lại. Để thay đổi kế hoạch, cần lập đề xuất mới."
            : "Phân công mới có hiệu lực ngay. Nhiệm kỳ không còn phù hợp sẽ kết thúc cùng ngày."}</p>
          {status.confirmHrManagerEnd && <label className="pc-end-head"><input type="checkbox" required
            checked={endHead} onChange={e => setEndHead(e.target.checked)} />
            Tôi xác nhận kết thúc nhiệm kỳ Trưởng phòng Nhân sự và thu hồi vai trò tương ứng.</label>}
          <label>Lý do (bắt buộc)<textarea required name="reason" rows={3} value={reason} maxLength={2000}
            onChange={e=>setReason(e.target.value)}/></label>
        </fieldset>
        {!!error && <Alert>{errorMessage(error)} <button type="button" className="text-button" onClick={reload}>Tải lại</button></Alert>}
        <div className="pc-pagination">
          <button type="button" className="button button-secondary" disabled={busy} onClick={close}>Đóng</button>
          <button type="submit" className="button button-primary" disabled={disabled}>{busy ? "Đang xử lý…" : "Xác nhận " + title.toLowerCase()}</button>
        </div>
      </form>
    </Modal>}
  </div>;
}

function ApplicationHistory({detail, reload}: {detail: Detail; reload: () => void}) {
  const {entry: {id}, version} = detail;
  const [result,setResult] = useState<{status?: ApplicationStatus; error?: unknown}>({});
  useEffect(() => {
    let current = true;
    personnelApi.applicationStatus(id,version).then(status => {
      if (current) setResult({status});
    },error => { if (current) setResult({error}); });
    return () => { current=false; };
  },[id,version]);
  const {status,error} = result;
  if (error || status && status.version !== version) return <Alert>
    {error ? errorMessage(error) : "Phiên bản đề xuất đã thay đổi."} <button className="text-button" onClick={reload}>Tải lại</button>
  </Alert>;
  if (!status) return <LoadingState />;
  const {receipt} = status;
  return <section className="panel pc-application">
    <h2>Thực hiện thay đổi</h2>
    <p><strong>{applicationLabels[status.state]}</strong> · Ngày nghiệp vụ {formatDate(status.businessDate)}</p>
    {!status.approvalEvidenceComplete && <Alert type="warning">Không xác minh được đầy đủ bằng chứng phê duyệt.</Alert>}
    {status.state === "SCHEDULED" && <p>Chỉ có thể áp dụng vào ngày {formatDate(detail.entry.effectiveDate)}.</p>}
    {status.state === "DATE_PASSED" && <p>Không thể áp dụng hồi tố hoặc sửa ngày đã duyệt.</p>}
    {status.approvalEvidenceComplete && status.problem && status.state !== "DATE_PASSED" && <Alert type="warning">{status.problem}</Alert>}
    <ApplicationActions detail={detail} status={status} reload={reload}/>
    {receipt && <>
      <h3>Lịch sử áp dụng</h3>
      <p>Tài khoản #{receipt.actorId} · {formatDateTime(receipt.appliedAt)} · Phân công #{receipt.assignmentId}</p>
      <p>Lý do · {receipt.reason}</p>
    </>}
  </section>;
}

function ChangeDetail({id}: {id:string}) {
  const {data,state,retry} = useResource(personnelApi.detail,id);
  const [editing,setEditing] = useState(false);
  if (!data) return <>{back}{state}</>;
  const {entry} = data;
  return <>{back}
    <PageHeader title={kinds[entry.kind]} eyebrow={entry.code} description={entry.employee.fullName+" · "+entry.employee.employeeCode}
      action={<div className="row-actions"><Link className="button button-secondary" to={base+"/history/"+entry.employee.employeeId}>Lịch sử phân công</Link>
        {data.canEdit && <button className="button button-primary" onClick={() => setEditing(true)}>Sửa bản nháp</button>}</div>} />
    <section className="panel pc-meta">
      <strong className={"pc-status pc-"+entry.status}>{statuses[entry.status]}</strong>
      <span>Ngày đề xuất hiệu lực <b>{formatDate(entry.proposedEffectiveDate)}</b></span>
      <span>Hiệu lực được duyệt <b>{formatDate(entry.effectiveDate)}</b></span>
      <span>Thời điểm áp dụng <b>{entry.appliedAt ? formatDateTime(entry.appliedAt) : "Chưa áp dụng"}</b></span>
      <span>Tạo bởi tài khoản #{data.requesterId} · {formatDateTime(data.createdAt)}</span>
      <p>Lý do · {data.reason || "Chưa cung cấp"}</p>
    </section>
    {entry.blocked && <Alert type="warning">Có vấn đề đang chặn xử lý. Phân công chưa được thay đổi bởi đề xuất này.</Alert>}
    <Comparison value={data} />
    {(entry.status === "APPROVED" || entry.status === "APPLIED") &&
      <ApplicationHistory key={entry.id+"-"+data.version} detail={data} reload={retry} />}
    <section className="panel"><h2>Phê duyệt và quyết định</h2>
      <ChangeWorkflow key={data.version} detail={data} reload={retry} />
      <p>{data.actions.map(a => kinds[a.type]).join(" + ")}{entry.currentStep && " · Bước hiện tại " + entry.currentStep}</p>
      {!data.steps.length && <p>Chưa có bước phê duyệt được ghi nhận.</p>}
      {data.steps.map(s => <p key={s.number}>Bước {s.number} · {approvalStep(s.code)} · {steps[s.decision ?? s.status] ?? s.status}
        {s.actorId && " · Tài khoản #"+s.actorId} {s.decidedAt && formatDateTime(s.decidedAt)}
        {s.reason && <small>Lý do · {s.reason}</small>}</p>)}
    </section>
    <section className="panel"><h2>Vấn đề cần xử lý</h2>
      {!data.issues.length && <p>Chưa ghi nhận vấn đề.</p>}
      {data.issues.map((issue,i) => <p key={i}>{issues[issue.code] ? issues[issue.code]+" ("+issue.code+")" : issue.code} · {issue.state === "OPEN" ?
        issue.blocking ? "Đang chặn" : "Đang mở" : "Đã xử lý"} · {formatDateTime(issue.createdAt)}
        {issue.resolvedAt && <small>Đã xử lý lúc {formatDateTime(issue.resolvedAt)}</small>}</p>)}
    </section>
    {editing && data.canEdit && <ChangeDraft detail={data} close={() => setEditing(false)}
      saved={() => { setEditing(false); retry(); }} reload={() => { setEditing(false); retry(); }}/>}
  </>;
}

function AssignmentHistory({employeeId}: {employeeId:string}) {
  const {data,state} = useResource(personnelApi.history,employeeId);
  if (!data) return <>{back}{state}</>;
  const period = (from:string,to:string|null) => <><strong>{from > data.businessDate ? "Tương lai" :
    to && to <= data.businessDate ? "Trước đây" : "Hiện tại"}</strong>
    <small>{formatDate(from)} – {to ? "trước "+formatDate(to) : "chưa có ngày kết thúc"}</small></>;
  return <>{back}<PageHeader title="Lịch sử phân công" description={data.employee.fullName+" · "+data.employee.employeeCode} />
    <section className="panel"><h2>Phân công nhân viên</h2>
      <p>Theo ngày nghiệp vụ {formatDate(data.businessDate)}. Không bao gồm đề xuất chưa áp dụng.</p>
      {data.assignments.length ? <div className="table-wrap"><table className="employee-table"><thead><tr>
        <th>Thời hạn</th><th>Phòng ban / Nhóm</th><th>Chức danh</th><th>Cấp quản lý</th></tr></thead>
        <tbody>{data.assignments.map(a => <tr key={a.id}><td>{period(a.from,a.to)}</td>
          <td>{a.department || "—"}<small>{a.team || "—"}</small></td><td>{a.position}</td><td>{levels[a.level]}</td></tr>)}</tbody>
      </table></div> : <p>Không có phân công trong phạm vi được xem.</p>}
    </section>
    <section className="panel"><h2>Nhiệm kỳ quản lý</h2>
      {!data.appointments.length && <p>Không có nhiệm kỳ trong phạm vi được xem.</p>}
      {data.appointments.map((a,i) => <p key={i}>{a.department} {a.team && " / "+a.team} · {period(a.from,a.to)}</p>)}
    </section></>;
}

export function MyTasksPage() {
  const [params,setParams] = useSearchParams();
  const [selected,setSelected] = useState<string>();
  const { account } = useAuth();
  const grant = (code:string) => hasGrant(account?.grants,code,nonSelfScopes);
  const personnel = ["decide_minor","decide_major_hr","decide_major_ceo"].some(p => grant("personnel_change."+p));
  const resignation = grant("resignation.decide_manager") || grant("resignation.decide_hr");
  const temporary = grant("temporary_inactive.decide_manager") || grant("temporary_inactive.decide_hr");
  const {data,state,retry,attempt} = useResource(personnelApi.inbox,params.toString(),personnel);
  useEffect(() => {
    // Discard the previous projection when returning to the tab or after a capability change.
    const refresh = () => { if (!document.hidden) retry(); };
    window.addEventListener("focus",refresh);
    document.addEventListener("visibilitychange",refresh);
    const interval = window.setInterval(refresh,30000);
    return () => {
      window.removeEventListener("focus",refresh);
      document.removeEventListener("visibilitychange",refresh);
      window.clearInterval(interval);
    };
  }, [retry]);
  const key = (row: InboxItem) => [row.entry.id,row.step,row.taskId,row.taskVersion,row.version].join("-");
  const preview = data?.items.find(row => key(row) === selected) ?? data?.items[0];
  function page(index: number) {
    const next = new URLSearchParams(params);
    next.set("page",String(index));
    setParams(next);
  }
  return <div className="page personnel-changes">
    <PageHeader title="Công việc của tôi" description="Đề xuất nhân sự đang chờ bạn quyết định."
      action={<button className="button button-secondary" onClick={retry}>Làm mới</button>} />
    {resignation && <ResignationTasks key={"res-"+params.toString()} search={params.get("search") ?? ""} refresh={attempt} />}
    {temporary && <InactiveTasks key={params.toString()} search={params.get("search") ?? ""} refresh={attempt} standalone={!personnel} />}
    <div className="pc-inbox">
      <section className="panel">
        <h2>{personnel ? "Chờ tôi duyệt" : "Tìm công việc"}{data && " · "+formatNumber(data.total)}</h2>
        <form className="pc-task-search" key={params.toString()} onSubmit={e => {
          e.preventDefault();
          const search = String(new FormData(e.currentTarget).get("search")).trim();
          setParams(search ? {search} : {});
        }}>
          <input name="search" aria-label="Tìm công việc" type="search" maxLength={150}
            placeholder="Mã đề xuất, mã hoặc tên nhân viên" defaultValue={params.get("search") ?? ""}/>
          <button className="button button-secondary">Tìm</button>
        </form>
        {state}
        {data && !data.items.length && <EmptyState title="Không có công việc phù hợp"
          description="Chỉ hiển thị bước duyệt bạn có thể thực hiện ở thời điểm hiện tại." />}
        {data?.items.map(row => <button type="button" key={key(row)} className="pc-task"
          onClick={() => setSelected(key(row))} aria-pressed={row === preview}>
          <strong>{row.entry.employee.fullName} · {kinds[row.entry.kind]}</strong>
          <small>{row.entry.code}</small>
          <span>Bước {row.step} · {approvalStep(row.stepCode)}</span>
        </button>)}
        {data && <div className="pc-pagination">
          <span>Trang {data.page+1}</span>
          <button className="button button-secondary" disabled={data.page===0} onClick={() => page(data.page-1)}>Trước</button>
          <button className="button button-secondary" disabled={(data.page+1)*data.size>=data.total} onClick={() => page(data.page+1)}>Sau</button>
        </div>}
      </section>
      {preview && <section className="panel pc-task-preview">
        <h2>Chi tiết công việc</h2><span className="pc-status">Chờ duyệt</span>
        <p>{preview.entry.code}</p>
        <strong>{kinds[preview.entry.kind]}</strong>
        <p>{preview.entry.employee.fullName} · {preview.entry.employee.employeeCode}</p>
        <p>Ngày đề xuất hiệu lực · {formatDate(preview.entry.proposedEffectiveDate)}</p>
        <p>Bước {preview.step} · {approvalStep(preview.stepCode)}</p>
        <Link className="button button-primary" to={base+"/"+preview.entry.id}>Mở đề xuất</Link>
      </section>}
    </div>
  </div>;
}

export function PersonnelChangesPage() {
  const {id,employeeId} = useParams();
  return <div className="page personnel-changes">{employeeId ? <AssignmentHistory employeeId={employeeId} /> :
    id ? <ChangeDetail key={id} id={id} /> : <Overview />}</div>;
}
