import { useCallback, useEffect, useState } from "react";
import { ChangeWorkflow } from "../components/ChangeWorkflow";
import type { InboxItem } from "../api/personnelChanges";
import { Link, useNavigate, useParams, useSearchParams } from "react-router-dom";
import { ApiRequestError, errorMessage } from "../api/client";
import { personnelApi, type Detail, type Kind, type ChangeStatus } from "../api/personnelChanges";
import { Alert, EmptyState, LoadingState, PageHeader } from "../components/Common";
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
};
const label = vi.navigation.personnelChanges;
const back = <Link className="text-button" to={base}>← Danh sách đề xuất</Link>;

function useResource<T>(load: (key: string) => Promise<T>, key: string) {
  const [attempt, setAttempt] = useState(0);
  const [result, setResult] = useState<{ key: string; attempt: number; data?: T; error?: unknown }>();
  useEffect(() => {
    let active = true;
    load(key).then(data => { if (active) setResult({key, attempt, data}); },
      error => { if (active) setResult({key, attempt, error}); });
    return () => { active = false; };
  }, [attempt, key, load]);
  const current = result?.key === key && result.attempt === attempt ? result : undefined;
  const retry = useCallback(() => setAttempt(value => value + 1), []);
  const error = current?.error;
  const state = !current ? <LoadingState /> : error ? <Alert>
    {error instanceof ApiRequestError && error.status === 403 ? "Bạn không có quyền xem dữ liệu này." : errorMessage(error)}
    {" "}<button type="button" className="text-button" onClick={retry}>Thử lại</button>
  </Alert> : null;
  return {data: current?.data, state, retry};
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
        issue.blocking ? "Đang chặn" : "Đang mở" : "Đã xử lý"} · {formatDateTime(issue.createdAt)}</p>)}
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
  const {data,state,retry} = useResource(personnelApi.inbox,params.toString());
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
    <PageHeader title="Công việc của tôi" description="Đề xuất biến động nhân sự đang chờ bạn quyết định."
      action={<button className="button button-secondary" onClick={retry}>Làm mới</button>} />
    <div className="pc-inbox">
      <section className="panel">
        <h2>Chờ tôi duyệt{data && " · "+formatNumber(data.total)}</h2>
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
