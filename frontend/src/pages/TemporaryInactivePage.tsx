import { useAuth } from "../context/AuthContext";
import { hasGrant, nonSelfScopes } from "../routes/permissions";
import { useEffect, useState } from "react";
import { Link, useNavigate, useParams, useSearchParams } from "react-router-dom";
import { inactive, type Action, type Actions, type Detail, type Entry, type Phase, type State } from "../api/temporaryInactive";
import { errorMessage } from "../api/client";
import { Alert, EmptyState, LoadingState, Modal, PageHeader, StatusBadge } from "../components/Common";
import { formatDate as date, formatDateTime as time, formatNumber } from "../utils/format";
import "./PersonnelChanges.css";
import "./TemporaryInactive.css";

const base="/temporary-inactive";
const states:Record<State,string>={
  DRAFT:"Bản nháp",PENDING:"Chờ duyệt",APPROVED:"Đã duyệt",COMPLETED:"Hoàn tất",CANCELLED:"Đã hủy",REJECTED:"Từ chối",
};
const phases:Record<Phase,string>={
  NONE:"Chưa áp dụng",UPCOMING:"Sắp bắt đầu",DUE:"Đến ngày áp dụng",EXPIRED:"Quá ngày bắt đầu",
  ACTIVE:"Đang tạm ngừng",RETURN_DUE:"Đến ngày quay lại",RETURN_OVERDUE:"Quá ngày quay lại",
  RETURNED:"Đã quay lại",ENDED_BY_RESIGNATION:"Kết thúc do nghỉ việc",INCONSISTENT:"Cần đối soát",
};
const labels:Record<Action,string>={
  edit:"Sửa bản nháp",submit:"Gửi duyệt",cancel:"Hủy đề xuất",approve:"Phê duyệt",reject:"Từ chối",
  reroute:"Xác định lại tuyến duyệt",apply:"Áp dụng tạm ngừng",return:"Ghi nhận quay lại",
  "early-return":"Quay lại sớm",recover:"Hủy kế hoạch đã duyệt",
  "record-issue":"Ghi nhận vấn đề",
};
const issues:Record<string,string>={
  DATE_PASSED:"Quá ngày bắt đầu",NOT_ELIGIBLE:"Không đủ điều kiện",STATUS_CONFLICT:"Xung đột trạng thái",
  OVERLAP:"Trùng kỳ",PERSONNEL_CONFLICT:"Trùng biến động nhân sự",LWD_CONFLICT:"Vượt ngày làm việc cuối",
  NO_APPROVER:"Chưa có người duyệt hợp lệ",AUTHORITY_CHANGED:"Thẩm quyền đã thay đổi",
  LEAVE_CONFLICT:"Trùng nghỉ phép đã duyệt",OVERTIME_CONFLICT:"Trùng tăng ca đã duyệt",
  ATTENDANCE_FINAL:"Kỳ công đã chốt",ATTENDANCE_SOURCE:"Nguồn công đã được sử dụng",
  PAYROLL_FINAL:"Kỳ lương đã duyệt",PAYROLL_SOURCE:"Nguồn lương đã được sử dụng",
  RETURN_OVERDUE:"Quá hạn quay lại",APPROVAL_EVIDENCE:"Thiếu bằng chứng duyệt",INVALID_SOURCE:"Cần đối soát kỳ",
};
const step=(code:string)=>code==="TI_MANAGER"?"Quản lý":"Nhân sự";
const range=(item:{startDate:string;endDate:string})=>date(item.startDate)+" – "+date(item.endDate);
const actor=(id:number|null)=>id?" · Tài khoản #"+id:"";

function useRead<T>(fetcher:(key:string)=>Promise<T>,key:string,refresh?:unknown,enabled=true) {
  const [n,retry]=useState(0);
  const [record,set]=useState<{key:string; refresh?:unknown; n:number; data?:T; error?:unknown}>();
  useEffect(()=>{
    let active=true;
    if (!enabled) return;
    fetcher(key).then(data=>{if(active)set({key,refresh,n,data});},error=>{if(active)set({key,refresh,n,error});});
    return ()=>{active=false;};
  },[fetcher,key,refresh,n,enabled]);
  const current=record?.key===key && record.n===n && record.refresh===refresh?record:undefined;
  const reload=()=>retry(v=>v+1);
  return {data:current?.data,reload,state:!current?<LoadingState/>:current.error?
    <Alert>{errorMessage(current.error)} <button type="button" className="text-button" onClick={reload}>Thử lại</button></Alert>:null};
}

function DraftForm({detail,close,done}:{detail?:Detail;close:()=>void;done:(id:number)=>void}) {
  const [q,search]=useState("");
  const {data,state}=useRead(inactive.candidates,q);
  const [busy,saving]=useState(false);
  const [error,fail]=useState("");
  const entry=detail?.entry;
  return <Modal title={entry?"Sửa đề xuất":"Đề xuất tạm ngừng làm việc"} description="Ngày kết thúc là ngày tạm ngừng cuối cùng." onClose={()=>{if(!busy)close();}}>
    <form className="pc-form ti-draft" onSubmit={async e=>{
      e.preventDefault();
      if (busy) return;
      const fields=new FormData(e.currentTarget);
      const field=(key:string)=>String(fields.get(key)??"").trim();
      if(!field("reason") || field("end")<field("start")) {fail("Kiểm tra lý do và khoảng ngày.");return;}
      saving(true);
      try {
        const result=await inactive.save({employeeId:entry?.employee.employeeId??Number(field("person")),
          startDate:field("start"),endDate:field("end"),reason:field("reason"),version:entry?.version},entry?.id);
        done(result.id);
      } catch(ex) {fail(errorMessage(ex));saving(false);}
    }}>
      <fieldset disabled={busy}>
        {entry?<strong>{entry.employee.fullName} · {entry.employee.employeeCode}</strong>:<>
          <label>Tìm nhân viên<input value={q} onChange={e=>search(e.target.value)} maxLength={150}/></label>
          {state}
          <label>Nhân viên<select required name="person" key={q} defaultValue="">
            <option value="">Chọn nhân viên</option>
            {data?.items.map(p=><option key={p.employeeId} value={p.employeeId}>{p.fullName} · {p.employeeCode}</option>)}
          </select></label>
        </>}
        <label>Ngày bắt đầu<input required type="date" name="start" min={data?.businessDate} defaultValue={entry?.startDate}/></label>
        <label>Ngày kết thúc<input required type="date" name="end" min={data?.businessDate} defaultValue={entry?.endDate}/></label>
        <label>Lý do<textarea rows={3} required maxLength={2000} name="reason" defaultValue={detail?.reason??""}/></label>
      </fieldset>
      {error&&<Alert>{error}</Alert>}
      <div className="pc-pagination"><button type="button" className="button button-secondary" disabled={busy} onClick={close}>Đóng</button>
        <button type="submit" className="button button-primary" disabled={busy||!data}>Lưu bản nháp</button></div>
    </form>
  </Modal>;
}

function Overview(){
  const [params,set]=useSearchParams();
  const [open,create]=useState(false);
  const navigate=useNavigate();
  const {data,state}=useRead(inactive.list,params.toString());
  const {account}=useAuth();
  const mayCreate=hasGrant(account?.grants,"temporary_inactive.create_self",["SELF"])
    || hasGrant(account?.grants,"temporary_inactive.create_for_others",nonSelfScopes);
  const choices=useRead(inactive.candidates,"",undefined,mayCreate);
  function go(key:string,value:string) {
    const next=new URLSearchParams(params);
    next.delete("page");
    if (value) next.set(key,value); else next.delete(key);
    set(next);
  }
  return <>
    <PageHeader title="Tạm ngừng làm việc" description="Theo dõi đề xuất, thời gian tạm ngừng và ngày quay lại."
      action={mayCreate&&!!choices.data?.items.length&&<button className="button button-primary" onClick={()=>create(true)}>Tạo đề xuất</button>}/>
    {open&&<DraftForm close={()=>create(false)} done={id=>navigate(base+"/"+id)}/>}
    {data&&<div className="pc-summary">
      {([["Chờ duyệt","pending"],["Sắp bắt đầu","upcoming"],["Đang tạm ngừng","active"],["Đã quay lại","returned"]] as const)
        .map(([name,key])=><section className="panel" key={key}><span>{name}</span><strong>{formatNumber(data.counts[key])}</strong></section>)}
    </div>}
    <section className="panel pc-list">
      <div className="ti-tabs">{[["Tất cả",""],["Đến ngày áp dụng","DUE"],["Kỳ hiện tại","ACTIVE"],["Cần xử lý","BLOCKED"],["Lịch sử","RETURNED"]].map(([name,phase])=>
        <button type="button" key={name} aria-pressed={(params.get("phase")??"")===phase}
          className="button button-secondary" onClick={()=>go("phase",phase)}>{name}</button>)}</div>
      <form className="pc-filters" key={params.toString()} onSubmit={e=>{
        e.preventDefault();
        const next=new URLSearchParams();
        new FormData(e.currentTarget).forEach((v,k)=>{if(String(v).trim())next.set(k,String(v).trim());});
        set(next);
      }}>
        <label>Tìm kiếm<input name="search" maxLength={150} placeholder="Tên, mã nhân viên, đề xuất" defaultValue={params.get("search")??""}/></label>
        <label>Phòng ban<input name="department" maxLength={150} defaultValue={params.get("department")??""}/></label>
        <label>Đề xuất<select name="status" defaultValue={params.get("status")??""}><option value="">Tất cả</option>
          {Object.entries(states).map(([k,v])=><option key={k} value={k}>{v}</option>)}</select></label>
        <label>Nhân viên<select name="employeeStatus" defaultValue={params.get("employeeStatus")??""}><option value="">Tất cả</option>
          <option value="ACTIVE">Đang làm việc</option><option value="TEMPORARILY_INACTIVE">Tạm ngừng làm việc</option><option value="RESIGNED">Đã nghỉ việc</option></select></label>
        <label>Thực hiện<select name="phase" defaultValue={params.get("phase")??""}><option value="">Tất cả</option>
          {Object.entries(phases).map(([k,v])=><option key={k} value={k}>{v}</option>)}<option value="BLOCKED">Cần xử lý</option></select></label>
        <label>Từ ngày<input name="from" type="date" defaultValue={params.get("from")??""}/></label>
        <label>Đến ngày<input name="to" type="date" defaultValue={params.get("to")??""}/></label>
        <div className="row-actions"><button className="button button-primary">Lọc</button>
          <button type="button" className="button button-secondary" onClick={()=>set({})}>Đặt lại</button></div>
      </form>
      {state}
      {data&&(data.items.length?<div className="table-wrap"><table className="employee-table"><thead><tr>
        <th>Nhân viên</th><th>Thời gian dự kiến</th><th>Đề xuất</th><th>Thực hiện</th><th>Chi tiết</th>
      </tr></thead><tbody>{data.items.map(item=><tr key={item.id}>
        <td><strong>{item.employee.fullName}</strong><small>{item.employee.employeeCode} · {item.employee.department}</small>
          <StatusBadge value={item.employee.employeeStatus}/></td>
        <td>{range(item)}</td><td><Approval item={item}/></td>
        <td>{phases[item.phase]}{item.blocked&&<small className="field-error">Có vấn đề cần xử lý</small>}</td>
        <td><Link to={base+"/"+item.id}>Xem đề xuất</Link><small>{item.code}</small></td>
      </tr>)}</tbody></table></div>:<EmptyState title="Không có đề xuất phù hợp" description="Chưa có dữ liệu trong phạm vi và bộ lọc hiện tại." />)}
      {data&&<div className="pc-pagination">
        <button className="button button-secondary" disabled={!data.page} onClick={()=>go("page",String(data.page-1))}>Trước</button>
        <span>Trang {data.page+1} · {formatNumber(data.counts.total)} đề xuất</span>
        <button className="button button-secondary" disabled={(data.page+1)*data.size>=data.counts.total} onClick={()=>go("page",String(data.page+1))}>Sau</button>
      </div>}
    </section>
  </>;
}

function Approval({item}:{item:Entry}){
  return <span className={"pc-status pc-"+item.status}>{states[item.status]}{item.step&&" · "+step(item.step)}</span>;
}

function Controls({detail,reload}:{detail:Detail;reload:()=>void}) {
  const item=detail.entry;
  const {data,state}=useRead(inactive.actions,item.id+"/actions?version="+item.version);
  const [chosen,choose]=useState<Action>();
  const [busy,sending]=useState(false);
  const [reason,write]=useState("");
  const [error,fail]=useState("");
  if (!data) return state;
  if (data.version!==item.version) return <Alert>Đề xuất đã thay đổi. <button onClick={reload}>Tải lại</button></Alert>;
  function close() {
    if (busy) return;
    if (error) {reload();return;}
    write("");choose(undefined);
  }
  async function execute(action:Action,availability:Actions) {
    if (busy||!reason.trim()||error) return;
    sending(true);
    try {
      await inactive.command(item.id,action,reason.trim(),availability);
      reload();
    } catch(ex){fail(errorMessage(ex));sending(false);}
  }
  return <>
    {data.problem&&<Alert type="warning">{data.problem}</Alert>}
    {["APPROVED","COMPLETED"].includes(item.status)&&!data.evidenceComplete&&<Alert type="warning">Chưa xác minh đầy đủ bằng chứng duyệt.</Alert>}
    <div className="ti-tabs">{data.actions.map(action=>
      <button type="button" key={action} data-ti={action}
        className={"button "+(["cancel","reject","recover","reroute"].includes(action)?"button-secondary":"button-primary")}
        onClick={()=>choose(action)}>{item.blocked&&["apply","return","early-return"].includes(action)?"Thử lại · ":""}{labels[action]}</button>)}</div>
    {chosen==="edit"?<DraftForm detail={detail} close={close} done={reload}/>:chosen&&
      <Modal title={labels[chosen]} description={item.code} onClose={close}>
        <form className="pc-form ti-command" onSubmit={e=>{e.preventDefault();void execute(chosen,data);}}>
          <strong>{item.employee.fullName} · {item.employee.employeeCode}</strong>
          <p>Kỳ dự kiến {range(item)}</p>
          {["apply","return","early-return"].includes(chosen)&&<p>Trạng thái thay đổi ngày {date(detail.businessDate)}. Các phiên đăng nhập hiện tại sẽ hết hiệu lực. Giữ nguyên phân công và vai trò.</p>}
          {chosen==="recover"&&<p>Lịch sử phê duyệt vẫn được lưu. Cần lập đề xuất mới để đổi thời gian.</p>}
          {chosen==="record-issue"&&<p>Kiểm tra lại và ghi nhận vướng mắc nếu còn tồn tại. Trạng thái nhân viên được giữ nguyên.</p>}
          {chosen==="reroute"&&<p>Hệ thống kiểm tra lại tuyến quản lý và quyền thực tế. Không chỉ định ngoài tuyến.</p>}
          <label>Lý do (bắt buộc)<textarea required maxLength={2000} rows={3} disabled={busy||!!error} value={reason} onChange={e=>write(e.target.value)}/></label>
          {error&&<Alert>{error} <button type="button" onClick={reload}>Tải lại</button></Alert>}
          <div className="pc-pagination">
            <button type="button" className="button button-secondary" disabled={busy} onClick={close}>Đóng</button>
            <button type="submit" className="button button-primary" disabled={!reason.trim()||busy||!!error}>Xác nhận {labels[chosen].toLowerCase()}</button>
          </div>
        </form>
      </Modal>}
  </>;
}

function RequestDetail({id}:{id:string}) {
  const {data,state,reload}=useRead(inactive.detail,id);
  if (!data) return state;
  const {entry:e,history:h}=data;
  const person=e.employee;
  return <>
    <Link to={base}>← Danh sách tạm ngừng</Link>
    <PageHeader title={person.fullName} description={person.employeeCode+" · "+[person.department,person.team].filter(Boolean).join(" / ")}/>
    <section className="panel">
      <h2>Đề xuất tạm ngừng làm việc</h2>
      <small>{e.code}</small>
      <div className="ti-grid">
        <div>Phê duyệt<small><Approval item={e}/></small></div>
        <div>Thực hiện<small>{phases[e.phase]}</small></div>
        <div>Trạng thái nhân viên<small><StatusBadge value={person.employeeStatus}/></small></div>
        <div>Ngày nghiệp vụ<small>{date(data.businessDate)}</small></div>
      </div>
      <p>Thời gian dự kiến <strong>{range(e)}</strong></p>
      {data.reason&&<p>Lý do · {data.reason}</p>}
      {data.lastWorkingDate&&<p>Ngày làm việc cuối cùng · {date(data.lastWorkingDate)}</p>}
      {e.actualEndDate&&<p>Kết thúc thực tế {date(e.actualEndDate)}{e.returnDate?" · Quay lại "+date(e.returnDate):""}</p>}
      <Controls detail={data} reload={reload}/>
    </section>
    {h.issues.length>0&&<section className="panel"><h2>Vấn đề cần xử lý</h2>
      {h.issues.map((issue,i)=><p key={i}>{issues[issue.code]??"Cần đối soát"} · {time(issue.createdAt)}
        <small>{issue.resolvedAt?"Đã xử lý "+time(issue.resolvedAt):issue.blocking?"Đang chặn":"Đang mở"}</small></p>)}
    </section>}
    <div className="ti-columns">
      <section className="panel"><h2>Phê duyệt và thực hiện</h2>
        <p>Tạo đề xuất{actor(data.requesterId)} · {time(h.createdAt)}</p>
        {h.submittedAt&&<p>Gửi duyệt · {time(h.submittedAt)}</p>}
        {h.approvals.map(s=><p key={s.number}>{s.number}. {step(s.code)} · {s.decision==="APPROVE"?"Đồng ý":s.decision==="REJECT"?"Từ chối":s.status==="CANCELLED"?"Đã hủy":"Chờ duyệt"}
          {actor(s.actorId)} {s.decidedAt&&time(s.decidedAt)}{s.reason&&<small>{s.reason}</small>}</p>)}
        {h.cancelledAt&&<p>Đã hủy · {time(h.cancelledAt)} {h.cancellationReason}</p>}
        {h.appliedAt&&<p>Bắt đầu tạm ngừng{actor(h.appliedBy)} · {time(h.appliedAt)}</p>}
        {h.endedAt&&<p>{e.phase==="ENDED_BY_RESIGNATION"?"Kết thúc do nghỉ việc":"Ghi nhận quay lại"}{actor(h.endedBy)} · {time(h.endedAt)}<small>{h.endReason}</small></p>}
        {h.routing.length>0&&<><h3>Tuyến duyệt</h3>{h.routing.map((r,i)=>
          <p key={i}>Bước {r.step} · {r.originalActor?"#"+r.originalActor+" → ":""}{r.assignedActor?"#"+r.assignedActor:"Chưa chỉ định"}
            <small>{r.reason}{actor(r.routedBy)} · {time(r.at)}</small></p>)}</>}
      </section>
      <section className="panel"><h2>Các kỳ đã duyệt</h2>
        {!data.periods.length&&<p>Chưa có kỳ tạm ngừng.</p>}
        {data.periods.map(p=><p key={p.requestId}><Link to={base+"/"+p.requestId}>{range(p)}</Link> · {phases[p.phase]}
          {p.returnDate&&<small>Quay lại {date(p.returnDate)}</small>}</p>)}
      </section>
    </div>
  </>;
}

export function InactiveTasks({search,refresh,standalone}:{search:string;refresh:unknown;standalone:boolean}){
  const [page,go]=useState(0);
  const {data,state}=useRead(inactive.inbox,new URLSearchParams({search,page:String(page)}).toString(),refresh);
  if (!data) return state;
  if (!page&&!data.total) return standalone?<EmptyState title="Không có công việc phù hợp"
    description="Chỉ hiển thị bước duyệt bạn có thể thực hiện ở thời điểm hiện tại."/>:null;
  return <section className="panel"><h2>Tạm ngừng làm việc · {data.total}</h2>
    {data.items.map(row=><p key={row.id}><Link to={base+"/"+row.id}>{row.employee.fullName} · {range(row)}</Link> <Approval item={row}/></p>)}
    {page>0&&<button className="button button-secondary" onClick={()=>go(page-1)}>Trước</button>}
    {(page+1)*data.size<data.total&&<button className="button button-secondary" onClick={()=>go(page+1)}>Sau</button>}
  </section>;
}

export default function TemporaryInactivePage(){
  const {id}=useParams();
  return <div className="page personnel-changes ti-page">{id?<RequestDetail key={id} id={id}/>:<Overview/>}</div>;
}
