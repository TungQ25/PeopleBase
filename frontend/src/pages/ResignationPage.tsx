import { useAuth } from "../context/AuthContext";
import { hasGrant, nonSelfScopes } from "../routes/permissions";
import { useEffect, useState } from "react";
import { Link, useParams, useSearchParams, useNavigate } from "react-router-dom";
import { resignations, type Action, type Actions, type Detail, type Entry, type Phase, type State } from "../api/resignations";
import { errorMessage } from "../api/client";
import { Alert, Modal, EmptyState, LoadingState, PageHeader, StatusBadge } from "../components/Common";
import { formatDate as date, formatDateTime as time, formatNumber } from "../utils/format";
import "./PersonnelChanges.css";
import "./ResignationPage.css";
import { LifecycleCasePanel } from "./lifecycle-tasks/LifecycleTasks";

const states:Record<State,string>={
  DRAFT:"Bản nháp",PENDING:"Chờ duyệt",APPROVED:"Đã duyệt",COMPLETED:"Hoàn tất",CANCELLED:"Đã hủy",REJECTED:"Từ chối",
};
const phases:Record<Phase,string>={
  NONE:"Chưa áp dụng",UPCOMING:"Chưa đến ngày nghỉ",DUE:"Đến ngày nghỉ",OVERDUE:"Quá ngày áp dụng",
  RECONCILING:"Đã áp dụng, chờ đối soát",COMPLETED:"Đã hoàn tất",INCONSISTENT:"Cần kiểm tra dữ liệu",
};

function useRead<T>(fetcher:(key:string)=>Promise<T>,key:string,refresh?:unknown,enabled=true) {
  const [attempt,retry]=useState(0);
  const [result,set]=useState<{key:string; refresh?:unknown; attempt:number; data?:T; error?:unknown}>();
  useEffect(()=>{
    if (!enabled) return;
    let active=true;
    fetcher(key).then(data=>{if(active)set({key,attempt,refresh,data});},error=>{if(active)set({key,attempt,refresh,error});});
    return ()=>{active=false;};
  },[fetcher,key,attempt,refresh,enabled]);
  const current=enabled && result?.key===key && result.refresh===refresh && result.attempt===attempt?result:undefined;
  return {data:current?.data,reload:()=>retry(v=>v+1),state:!enabled?null:!current?<LoadingState/>:current.error?
    <Alert>{errorMessage(current.error)} <button type="button" className="text-button" onClick={()=>retry(v=>v+1)}>Thử lại</button></Alert>:null};
}

function Progress({item}:{item:Entry}) {
  return <><span className={"pc-status pc-"+item.status}>{states[item.status]}</span>
    <small>{phases[item.phase]}</small>{item.blocked&&<small className="field-error">Có vướng mắc cần xử lý</small>}</>;
}

const actionNames:Record<Action,string>={
  edit:"Sửa bản nháp",submit:"Gửi duyệt",cancel:"Hủy bản nháp",approve:"Phê duyệt",reject:"Từ chối",
  reroute:"Xác định lại tuyến duyệt",apply:"Áp dụng nghỉ việc",retry:"Thử áp dụng lại",
  "record-issue":"Ghi nhận vướng mắc",reconcile:"Hoàn tất đối soát",exceptions:"Kiểm tra nguồn",
};
const problems:Record<string,string>={
  DATE_PASSED:"Ngày làm việc cuối cùng đã qua.",NOT_ELIGIBLE:"Nhân viên không đủ điều kiện.",
  OVERLAP:"Đã có đơn đang xử lý.",NO_APPROVER:"Chưa có người duyệt hợp lệ.",AUTHORITY_CHANGED:"Tuyến duyệt đã thay đổi.",
  PERSONNEL_CONFLICT:"Có kế hoạch nhân sự hoặc phân công tương lai xung đột.",INACTIVE_CONFLICT:"Cần kiểm tra kỳ tạm ngừng.",
  APPROVAL_EVIDENCE:"Thiếu bằng chứng duyệt.",UPCOMING:"Chưa đến ngày áp dụng.",OVERDUE:"Quá ngày áp dụng. Cần báo chủ sở hữu.",
  HR_BINDING:"Kiểm tra nhiệm kỳ và quyền Trưởng phòng Nhân sự.",RECONCILIATION_REQUIRED:"Chờ đối soát hợp đồng, phép và làm thêm giờ.",
  TEMPORAL_CONFLICT:"Dữ liệu nguồn đang tham chiếu kỳ trạng thái hoặc phân công cần kết thúc.",SOURCE_CHANGED:"Dữ liệu nguồn đã thay đổi",
};

function DraftForm({mine,detail,close,done}:{mine:boolean;detail?:Detail;close:()=>void;done:(id:number)=>void}) {
  const [q,search]=useState("");
  const {account}=useAuth();
  const {data,state}=useRead(resignations.candidates,q,undefined,!detail);
  const [busy,saving]=useState(false);
  const [error,fail]=useState("");
  const entry=detail?.entry;
  const target=entry?.employee??(mine?data?.items.find(p=>p.employeeId===account?.employeeId):undefined);
  return <Modal title={entry?"Sửa đơn nghỉ việc":"Tạo đơn nghỉ việc"}
      description="Ngày làm việc cuối cùng được tính trọn ngày. Để đổi ngày đã lưu, hãy hủy hoặc rút đơn và lập lại."
      onClose={()=>{if(!busy)close();}}>
    <form className="pc-form rs-draft" onSubmit={async e=>{
      e.preventDefault();
      if (busy) return;
      const fields=new FormData(e.currentTarget);
      const field=(key:string)=>String(fields.get(key)??"").trim();
      if(!field("reason")) {fail("Vui lòng nhập lý do.");return;}
      saving(true);
      try {
        const result=await resignations.save({employeeId:target?.employeeId??Number(field("person")),
          proposedLwd:entry?.proposedLwd??field("lwd"),reason:field("reason"),version:entry?.version},entry?.id);
        done(result.id);
      } catch(ex) {fail(errorMessage(ex));saving(false);}
    }}>
      <fieldset disabled={busy}>
        {state}
        {target?<strong>{target.fullName} · {target.employeeCode}</strong>:!mine&&<>
          <label>Tìm nhân viên<input value={q} onChange={e=>search(e.target.value)} maxLength={150}/></label>
          <label>Nhân viên<select required name="person" key={q} defaultValue="">
            <option value="">Chọn nhân viên</option>
            {data?.items.filter(p=>p.employeeId!==account?.employeeId).map(p=>
              <option key={p.employeeId} value={p.employeeId}>{p.fullName} · {p.employeeCode}</option>)}
          </select></label>
        </>}
        <label>Ngày làm việc cuối cùng<input required type="date" name="lwd" readOnly={!!entry}
          min={data?.businessDate} max="9999-12-30" defaultValue={entry?.proposedLwd}/></label>
        <label>Lý do<textarea rows={3} required maxLength={2000} name="reason" defaultValue={detail?.reason??""}/></label>
      </fieldset>
      {error&&<Alert>{error}</Alert>}
      <div className="pc-pagination"><button type="button" className="button button-secondary" disabled={busy} onClick={close}>Đóng</button>
        <button type="submit" className="button button-primary" disabled={busy||(!entry&&!data)||(mine&&!target)}>Lưu bản nháp</button></div>
    </form>
  </Modal>;
}

function Exceptions({id}:{id:number}) {
  const {data,state}=useRead(resignations.sources,String(id));
  if (!data) return state;
  return <div className="rs-grid pc-source">
    <div>Căn cứ hợp đồng<small>{data.contractResolved?"Đủ căn cứ":"Chưa đủ căn cứ"}</small></div>
    <div>Đơn phép cần xử lý<small>{formatNumber(data.leaveRequests)}</small></div>
    <div>Đơn làm thêm cần xử lý<small>{formatNumber(data.overtimeRequests)}</small></div>
  </div>;
}

function Controls({detail,reload}:{detail:Detail;reload:()=>void}) {
  const item=detail.entry;
  const {data,state}=useRead(resignations.actions,"/"+item.id+"/actions?version="+item.version);
  const [chosen,choose]=useState<Action>();
  const [busy,sending]=useState(false);
  const [reason,setReason]=useState("");
  const [error,fail]=useState("");
  if (!data) return state;
  if (data.version!==item.version) return <Alert>Đơn đã thay đổi. <button onClick={reload}>Tải lại</button></Alert>;
  const title=(action:Action)=>action==="cancel"&&item.status==="PENDING"?"Rút đơn":actionNames[action];
  const applying=chosen==="apply"||chosen==="retry";
  function close() {
    if (!busy) { if(error)reload(); else choose(undefined); }
  }
  async function execute(action:Action,availability:Actions,fields:FormData) {
    if (busy||error) return;
    const reason=String(fields.get("reason")??"").trim();
    if (!reason) return;
    sending(true);
    try {
      await resignations.command(item.id,action,reason,fields.get("endHead")==="on",availability);
      reload();
    } catch(ex){fail(errorMessage(ex));sending(false);}
  }
  return <>
    {data.problem&&<Alert type="warning">{problems[data.problem]??"Cần kiểm tra dữ liệu nguồn."}</Alert>}
    {data.actions.includes("exceptions")&&<Exceptions id={item.id}/>}
    <div className="rs-actions">{data.actions.filter(a=>a!=="exceptions").map(action=>
      <button type="button" key={action} data-resignation={action}
        className={"button "+(["cancel","reject","reroute"].includes(action)?"button-secondary":"button-primary")}
        onClick={()=>{setReason("");choose(action);}}>{title(action)}</button>)}</div>
    {chosen==="edit"?<DraftForm mine={false} detail={detail} close={close} done={reload}/>:chosen&&
      <Modal title={title(chosen)} description={item.code} onClose={close}>
        <form className="pc-form rs-command" onSubmit={e=>{e.preventDefault();void execute(chosen,data,new FormData(e.currentTarget));}}>
          <strong>{item.employee.fullName} · {item.employee.employeeCode}</strong>
          <p>Ngày làm việc cuối cùng · {date(item.approvedLwd??item.proposedLwd)}</p>
          {applying&&<p>Nhân viên nghỉ từ {date(item.effectiveDate)}. Kết thúc phân công và nhiệm kỳ, vô hiệu hóa tài khoản và thu hồi phiên. Đối soát tiếp tục sau khi nghỉ.</p>}
          {applying&&data.endsHrHead&&<label className="pc-end-head"><input type="checkbox" name="endHead" required/>Xác nhận kết thúc quyền HR_MANAGER cùng nhiệm kỳ Trưởng phòng Nhân sự.</label>}
          {chosen==="reroute"&&<p>Hệ thống xác định lại người duyệt theo chức vụ và quyền hiện tại.</p>}
          {chosen==="reconcile"&&<p>Kiểm tra lại căn cứ kết thúc hợp đồng, phép và làm thêm trước khi hoàn tất hồ sơ. Không quyết toán lương.</p>}
          <label>Lý do (bắt buộc)<textarea required name="reason" value={reason} onChange={e=>setReason(e.target.value)} maxLength={2000} rows={3} disabled={busy||!!error}/></label>
          {error&&<Alert>{error} <button type="button" onClick={reload}>Tải lại</button></Alert>}
          <div className="pc-pagination">
            <button type="button" className="button button-secondary" disabled={busy} onClick={close}>Đóng</button>
            <button type="submit" className="button button-primary" disabled={busy||!!error||!reason.trim()}>Xác nhận {title(chosen).toLowerCase()}</button>
          </div>
        </form>
      </Modal>}
  </>;
}

export function ResignationTasks({search,refresh}:{search:string;refresh:unknown}) {
  const [page,go]=useState(0);
  const {data,state}=useRead(resignations.inbox,new URLSearchParams({search,page:String(page),size:"10"}).toString(),refresh);
  if (!data) return state;
  return <section className="panel rs-inbox"><h2>Đơn nghỉ việc chờ tôi duyệt · {formatNumber(data.total)}</h2>
    {data.items.map(item=><p key={item.id}><Link to={"/resignations/"+item.id}>{item.employee.fullName} · {item.code}</Link>
      <small>Ngày làm việc cuối cùng dự kiến · {date(item.proposedLwd)}</small></p>)}
    {page>0&&<button className="button button-secondary" onClick={()=>go(page-1)}>Trước</button>}
    {(page+1)*10<data.total&&<button className="button button-secondary" onClick={()=>go(page+1)}>Sau</button>}
  </section>;
}

function Directory({mine,base}:{mine:boolean;base:string}) {
  const [params,set]=useSearchParams();
  const {data,state}=useRead(resignations.list,(mine?"/me":"")+"?"+params.toString());
  const current=data?.current;
  const {account}=useAuth();
  const [open,create]=useState(false);
  const navigate=useNavigate();
  const mayCreate=mine?hasGrant(account?.grants,"resignation.create_self",["SELF"]):
    hasGrant(account?.grants,"resignation.create_for_others",nonSelfScopes);
  const choices=useRead(resignations.candidates,"",undefined,mayCreate);
  const allowed=choices.data?.items.some(p=>(p.employeeId===account?.employeeId)===mine);
  function page(index:number) {
    const next=new URLSearchParams(params);
    next.set("page",String(index));
    set(next);
  }
  return <>
    <PageHeader title={mine?"Đơn nghỉ việc của tôi":"Quản lý nghỉ việc"}
      description="Theo dõi phê duyệt, ngày làm việc cuối cùng và tiến độ đối soát."
      action={allowed&&<button className="button button-primary" onClick={()=>create(true)}>{mine?"Tạo đơn nghỉ việc":"Lập hộ đơn nghỉ việc"}</button>}/>
    {open&&<DraftForm mine={mine} close={()=>create(false)} done={id=>navigate(base+"/"+id)}/>}
    {data&&<div className="pc-summary">
      {([["Tổng số đơn","total"],["Chờ duyệt","pending"],["Chờ áp dụng","scheduled"],["Đang đối soát","reconciling"]] as const)
        .map(([name,key])=><section className="panel" key={key}><span>{name}</span><strong>{formatNumber(data.counts[key])}</strong></section>)}
    </div>}
    {mine&&data&&<section className="panel"><h2>Đơn đang xử lý</h2>
      {current?<div className="rs-grid"><Link to={base+"/"+current.id}>{current.code}</Link>
        <div><Progress item={current}/></div><div>Ngày làm việc cuối cùng<small>{date(current.approvedLwd??current.proposedLwd)} {!current.approvedLwd&&"(dự kiến)"}</small></div>
        <div>Ngày nghỉ hiệu lực<small>{date(current.effectiveDate)}</small></div></div>:<p>Không có đơn đang xử lý.</p>}
    </section>}
    <section className="panel pc-list">
      <h2>{mine?"Lịch sử đơn nghỉ việc":"Danh sách đơn nghỉ việc"}</h2>
      <form className="pc-filters" key={params.toString()} onSubmit={event=>{
        event.preventDefault();
        const next=new URLSearchParams();
        new FormData(event.currentTarget).forEach((value,key)=>{if(String(value).trim())next.set(key,String(value).trim());});
        set(next);
      }}>
        <label>Tìm kiếm<input name="search" maxLength={150} placeholder={mine?"Mã đơn":"Mã đơn, tên, mã nhân viên"} defaultValue={params.get("search")??""}/></label>
        {!mine&&<label>Phòng ban<input name="department" maxLength={150} defaultValue={params.get("department")??""}/></label>}
        <label>Trạng thái đơn<select name="status" defaultValue={params.get("status")??""}><option value="">Tất cả</option>
          {Object.entries(states).map(([k,v])=><option key={k} value={k}>{v}</option>)}</select></label>
        <label>Tiến độ<select name="phase" defaultValue={params.get("phase")??""}><option value="">Tất cả</option>
          <option value="SCHEDULED">Chờ áp dụng</option><option value="BLOCKED">Có vướng mắc</option>
          {Object.entries(phases).map(([k,v])=><option key={k} value={k}>{v}</option>)}</select></label>
        <label>Ngày làm cuối từ<input name="from" type="date" defaultValue={params.get("from")??""}/></label>
        <label>Đến ngày<input name="to" type="date" defaultValue={params.get("to")??""}/></label>
        <div className="rs-actions"><button className="button button-primary">Lọc</button>
          <button type="button" className="button button-secondary" onClick={()=>set({})}>Đặt lại</button></div>
      </form>
      {state}
      {data&&(data.items.length?<div className="table-wrap"><table className="employee-table"><thead><tr>
        <th>Mã đơn</th>{!mine&&<th>Nhân viên</th>}<th>Ngày làm cuối dự kiến</th><th>Ngày làm cuối đã duyệt</th>
        <th>Nghỉ từ ngày</th><th>Tiến độ</th>
      </tr></thead><tbody>{data.items.map(item=><tr key={item.id}>
        <td><Link to={base+"/"+item.id}>{item.code}</Link></td>
        {!mine&&<td><strong>{item.employee.fullName}</strong><small>{[item.employee.employeeCode,item.employee.department].filter(Boolean).join(" · ")}</small>
          <StatusBadge value={item.employee.employeeStatus}/></td>}
        <td><span className="pc-mobile">Làm cuối dự kiến · </span>{date(item.proposedLwd)}</td>
        <td><span className="pc-mobile">Làm cuối đã duyệt · </span>{date(item.approvedLwd)}</td>
        <td><span className="pc-mobile">Nghỉ từ ngày · </span>{date(item.effectiveDate)}</td>
        <td><Progress item={item}/></td>
      </tr>)}</tbody></table></div>:<EmptyState title="Không có đơn phù hợp" description="Chưa có dữ liệu trong phạm vi và bộ lọc hiện tại." />)}
      {data&&<div className="pc-pagination">
        <button className="button button-secondary" disabled={!data.page} onClick={()=>page(data.page-1)}>Trước</button>
        <span>Trang {data.page+1} · {formatNumber(data.counts.total)} đơn</span>
        <button className="button button-secondary" disabled={(data.page+1)*data.size>=data.counts.total} onClick={()=>page(data.page+1)}>Sau</button>
      </div>}
    </section>
  </>;
}

function RequestDetail({path,base}:{path:string;base:string}) {
  const {data,state,reload}=useRead(resignations.detail,path);
  if (!data) return state;
  const {entry,history,completion}=data;
  const person=entry.employee;
  return <>
    <Link to={base}>← Danh sách đơn nghỉ việc</Link>
    <PageHeader title={person.fullName} description={[person.employeeCode,person.position,person.department,person.team].filter(Boolean).join(" · ")}/>
    <section className="panel">
      <h2>Đơn nghỉ việc · {entry.code}</h2>
      <div className="rs-grid">
        <div><Progress item={entry}/></div>
        <div>Nhân viên<small><StatusBadge value={person.employeeStatus}/></small></div>
        {completion.accountStatus&&<div>Tài khoản<small>{completion.accountStatus==="NONE"?"Chưa có tài khoản":<StatusBadge value={completion.accountStatus}/>}</small></div>}
        <div>Ngày nghiệp vụ<small>{date(data.businessDate)}</small></div>
      </div>
      <div className="rs-grid rs-dates">
        <div>Ngày làm cuối dự kiến<strong>{date(entry.proposedLwd)}</strong></div>
        <div>Ngày làm cuối đã duyệt<strong>{date(entry.approvedLwd)}</strong></div>
        <div>Ngày nghỉ hiệu lực<strong>{date(entry.effectiveDate)}</strong></div>
      </div>
      {data.reason&&<p>Lý do · {data.reason}</p>}
    </section>
    <section className="panel"><h2>Thao tác và đối soát</h2><Controls key={entry.version} detail={data} reload={reload}/></section>
    <div className="rs-columns">
      <section className="panel"><h2>Lịch sử xử lý</h2>
        <p>Tạo đơn · {time(history.createdAt)}</p>
        {history.submittedAt&&<p>Gửi duyệt · {time(history.submittedAt)}</p>}
        {history.approvals.map(s=><p key={s.number}>Bước {s.number} · {s.code==="RES_MANAGER"?"Quản lý":"Nhân sự"} · {s.decision==="APPROVE"?"Đồng ý":s.decision==="REJECT"?"Từ chối":s.status==="CANCELLED"?"Đã hủy":"Chờ duyệt"}
          {s.actorId&&" · Tài khoản #"+s.actorId} {s.decidedAt&&time(s.decidedAt)}{s.reason&&<small>{s.reason}</small>}</p>)}
        {history.decidedAt&&<p>{entry.status==="REJECTED"?"Từ chối":"Đã duyệt"} · {time(history.decidedAt)}</p>}
        {history.cancelledAt&&<p>Đã hủy · {time(history.cancelledAt)} {history.cancellationReason}</p>}
        {completion.appliedAt&&<p>Áp dụng nghỉ việc · {time(completion.appliedAt)}</p>}
        {completion.reconciledAt&&<p>Hoàn tất đối soát · {time(completion.reconciledAt)}</p>}
      </section>
      <section className="panel"><h2>Bàn giao và đối soát</h2>
        <p>{completion.reconciledAt?"Đã ghi nhận đối soát.":"Chưa có xác nhận hoàn tất đối soát."}</p>
        {history.issues.map((item,i)=><p key={i}>{item.resolvedAt?"Đã xử lý":item.blocking?"Đang chặn":"Đang mở"} · {time(item.createdAt)}
          <small>{problems[item.code]??"Cần kiểm tra hồ sơ"} {item.resolvedAt&&time(item.resolvedAt)}</small></p>)}
        <p>Checklist bàn giao độc lập với việc áp dụng nghỉ việc và hoàn tất đối soát. Trạng thái đơn không xác nhận quyết toán lương.</p>
      </section>
    </div>
    {base === "/resignations" && <LifecycleCasePanel employeeId={String(person.employeeId)} kind="OFFBOARDING" resignationId={String(entry.id)} />}
  </>;
}

export default function ResignationPage({mine}:{mine:boolean}) {
  const {id}=useParams();
  const base=mine?"/my-resignation":"/resignations";
  if (id&&!/^[1-9]\d*$/.test(id)) return <Alert>Mã đơn không hợp lệ.</Alert>;
  return <div className="page personnel-changes rs-page">{id?
    <RequestDetail path={(mine?"/me/":"/")+id} base={base}/>:<Directory mine={mine} base={base}/>}</div>;
}
