import { useEffect, useRef, useState } from "react";
import type { FormEvent, KeyboardEvent, ReactNode } from "react";
import type { EffectiveGrant } from "../../types";
import { Alert, LoadingState, Modal, PageHeader, TableScroll } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { readSession } from "../../api/session";
import { ApiRequestError, errorMessage } from "../../api/client";
import { kpiApi } from "../../api/kpiFoundation";
import type { Cycle, Definition, History, Page, Policies, Policy } from "../../api/kpiFoundation";
import { hasGrant } from "../../routes/permissions";
import { aggregations, cycleStates, deadlineInstant, kpiLabels, localDeadline, monthBoundaries, needsReload, nextCycleState, scoringMethods, sources, units } from "./foundationModel";
import "./KPIFoundationPage.css";
import { ScoringPreview } from "./ScoringPreview";
import { formatDateTime } from "../../utils/format";
import {systemMetrics,observationRule,metricState} from "./systemMetrics";

const label = (value: string) => kpiLabels[value] ?? value;
const tabs = ["Kỳ KPI", "Tiêu chí KPI", "Chính sách điểm và xếp loại", "Lịch sử phiên bản"];
type Editor = {kind:"cycle"; source?:Cycle} | {kind:"definition";source?:Definition} | {kind:"transition";source:Cycle} | {kind:"policy";source:Policy;policyKind:string};

export default function KPIFoundationPage() {
  const { account } = useAuth(); const token=readSession()?.accessToken;
  if(!account || !token)return null;
  return <Foundation key={JSON.stringify([token,account.grants,account.version])} token={token} grants={account.grants} />;
}
function Foundation({token,grants}:{token:string;grants:EffectiveGrant[]}) {
  const [tab,setTab]=useState(0), [revision,reload]=useState(0),[search,setSearch]=useState(""),[status,setStatus]=useState(""),[year,setYear]=useState(""),[month,setMonth]=useState(""),[page,setPage]=useState(0);
  const loadKey=JSON.stringify([token,revision,search,status,year,month,page,tab]);
  const [loaded,setData]=useState<{key:string;cycles:Page<Cycle>;definitions:Page<Definition>;policies:Policies}>();
  const data=loaded?.key===loadKey?loaded:undefined;
  const [error,setError]=useState(""),[detail,setDetail]=useState<Cycle|Definition>(),[editor,setEditor]=useState<Editor>(),[history,setHistory]=useState<History[]>(),[busy,setBusy]=useState(false);
  const request=useRef<AbortController|null>(null);
  const tabRefs=useRef<(HTMLButtonElement|null)[]>([]);
  function selectTab(index:number){setTab(index);setStatus("");setPage(0);setDetail(undefined);setHistory(undefined);}
  function tabKey(event:KeyboardEvent<HTMLButtonElement>,index:number){
    const next=event.key==="ArrowRight"?(index+1)%tabs.length:event.key==="ArrowLeft"?(index+tabs.length-1)%tabs.length:event.key==="Home"?0:event.key==="End"?tabs.length-1:undefined;
    if(next!==undefined){event.preventDefault();selectTab(next);tabRefs.current[next]?.focus();}
  }
  useEffect(()=>{const controller=new AbortController();const api=kpiApi(token,controller.signal);
    const q=new URLSearchParams({search,page:String(page)});if(status)q.set("status",status);if(year)q.set("year",year);if(month)q.set("month",month);
    const d=new URLSearchParams({search,page:String(page)});if(status && ["ACTIVE","INACTIVE"].includes(status))d.set("status",status);
    Promise.all([api.cycles(tab===0?q.toString():""),api.definitions(tab===1?d.toString():""),api.policies()]).then(([cycles,definitions,policies])=>{
      if(!controller.signal.aborted && readSession()?.accessToken===token){setData({key:loadKey,cycles,definitions,policies});setError("");}
    }).catch(e=>{if(!controller.signal.aborted)setError(errorMessage(e));});return()=>controller.abort();
  },[token,revision,search,status,year,month,page,tab,loadKey]);
  useEffect(()=>()=>request.current?.abort(),[]);
  function reset(){setEditor(undefined);setDetail(undefined);setHistory(undefined);reload(v=>v+1);}
  async function inspect(kind:"cycle"|"definition",id:number) {
    request.current?.abort();const c=new AbortController();request.current=c;setError("");setBusy(true);
    try {const api=kpiApi(token,c.signal);const value=kind==="cycle"?await api.cycle(id):await api.definition(id);
      if(!c.signal.aborted && readSession()?.accessToken===token){setDetail(value);setHistory(undefined);}
    }catch(e){if(!c.signal.aborted)setError(errorMessage(e));}finally{if(!c.signal.aborted)setBusy(false);}
  }
  async function showHistory(type:string,id:number){setError("");request.current?.abort();const c=new AbortController();request.current=c;
    try {const value=await kpiApi(token,c.signal).history(type,id);if(!c.signal.aborted && readSession()?.accessToken===token)setHistory(value);}
    catch(e){if(!c.signal.aborted)setError(errorMessage(e));}}
  const can=(action:string)=>hasGrant(grants,"kpi."+action+".manage",["ORGANIZATION"]);
  const list=tab===0?data?.cycles:data?.definitions;
  return <div className="page kpi-foundation"><PageHeader title="Kỳ và tiêu chí KPI" eyebrow="Quản lý KPI" description="Kỳ tháng dương lịch, tiêu chí tái sử dụng và chính sách có phiên bản." />
    <div role="tablist" aria-label="Cấu hình KPI" className="kpi-tabs">{tabs.map((name,i)=><button key={name} id={`kpi-tab-${i}`} ref={node=>{tabRefs.current[i]=node;}} role="tab" aria-controls="kpi-foundation-panel" tabIndex={tab===i?0:-1} aria-selected={tab===i} onClick={()=>selectTab(i)} onKeyDown={event=>tabKey(event,i)}>{name}</button>)}</div>
    <div role="tabpanel" id="kpi-foundation-panel" aria-labelledby={`kpi-tab-${tab}`} tabIndex={0}>
    {error&&<Alert>{error}<button className="button button-secondary" onClick={reset}>Tải lại dữ liệu</button></Alert>}
    {busy&&<LoadingState label="Đang tải chi tiết…" />}
    {!data&&!error?<LoadingState label="Đang tải cấu hình KPI…" />:data&&<>
      {tab<2&&<><div className="panel kpi-filters"><Field label="Tìm kiếm"><input value={search} onChange={e=>{setSearch(e.target.value);setPage(0);}} /></Field>
        <Field label="Trạng thái"><select value={status} onChange={e=>{setStatus(e.target.value);setPage(0);}}><option value="">Tất cả</option>{(tab===0?cycleStates:["ACTIVE","INACTIVE"]).map(s=><option key={s} value={s}>{label(s)}</option>)}</select></Field>
        {tab===0&&<><Field label="Năm"><input type="number" min="1" max="9998" value={year} onChange={e=>{setYear(e.target.value);setPage(0);}} /></Field><Field label="Tháng"><select value={month} onChange={e=>{setMonth(e.target.value);setPage(0);}}><option value="">Tất cả</option>{Array.from({length:12},(_,i)=><option key={i} value={i+1}>{i+1}</option>)}</select></Field></>}
      </div><div className="kpi-actions"><p>{list?.total} {tab===0?"kỳ KPI":"tiêu chí hiện hành"}</p>{can(tab===0?"cycle":"definition")&&<button className="button button-primary" onClick={()=>setEditor({kind:tab===0?"cycle":"definition"})}>{tab===0?"Tạo kỳ KPI":"Tạo tiêu chí"}</button>}</div>
      <TableScroll label={tabs[tab]}><table><thead><tr>{(tab===0?["Mã kỳ","Thời gian","Trạng thái","Thao tác"]:["Mã tiêu chí","Tên tiêu chí","Đơn vị","Phương pháp","Revision / Trạng thái","Thao tác"]).map(t=><th key={t}>{t}</th>)}</tr></thead><tbody>
        {tab===0?data.cycles.items.map(c=><tr key={c.id}><td>{c.code}</td><td>{c.start_date} – {c.end_date}</td><td>{label(c.status)}</td><td><button className="button button-secondary" onClick={()=>void inspect("cycle",c.id)}>Xem chi tiết</button></td></tr>):data.definitions.items.map(d=><tr key={d.id}><td>{d.code}</td><td>{d.name}</td><td>{label(d.measurement_unit)}</td><td>{label(d.scoring_method)}</td><td>{d.revision_no} / {label(d.status)}</td><td><button className="button button-secondary" onClick={()=>void inspect("definition",d.id)}>Xem chi tiết</button></td></tr>)}
        {list?.items.length===0&&<tr><td colSpan={tab===0?4:6}>Chưa có dữ liệu phù hợp.</td></tr>}
      </tbody></table></TableScroll><div className="kpi-actions"><button className="button button-secondary" disabled={page===0} onClick={()=>setPage(p=>p-1)}>Trang trước</button><span>Trang {page+1}</span><button className="button button-secondary" disabled={!list || (page+1)*20>=list.total} onClick={()=>setPage(p=>p+1)}>Trang sau</button></div></>}
      {tab===2&&<><section className="panel kpi-card"><h2>Chính sách V1</h2><p>Trần điểm cố định150%. Điểm cuối làm tròn HALF_UP hai chữ số; không làm tròn trung gian. Hệ số xếp loại chỉ để tham chiếu, không tạo tiền thưởng.</p>
        <TableScroll label="Phiên bản chính sách"><table><thead><tr><th>Loại</th><th>Mã</th><th>Revision</th><th>Thao tác</th></tr></thead><tbody>{([...[...data.policies.scoring].map(p=>({p,kind:"scoring",name:"Điểm"})),...[...data.policies.rating].map(p=>({p,kind:"rating",name:"Xếp loại"}))]).map(({p,kind,name})=><tr key={kind+p.id}><td>{name}</td><td>{p.code}</td><td>{p.revision_no}</td><td>{data.policies.canManage&&<button className="button button-secondary" onClick={()=>setEditor({kind:"policy",source:p,policyKind:kind})}>Tạo revision</button>}</td></tr>)}</tbody></table></TableScroll>
        <TableScroll label="Ngưỡng xếp loại"><table><thead><tr><th>Policy</th><th>Xếp loại</th><th>Khoảng điểm</th><th>Hệ số</th></tr></thead><tbody>{data.policies.bands.map(b=><tr key={b.policy_id+b.rating}><td>{data.policies.rating.find(p=>p.id===b.policy_id)?.code} · r{data.policies.rating.find(p=>p.id===b.policy_id)?.revision_no}</td><td>{b.rating}</td><td>{b.score_span}</td><td>{b.coefficient}</td></tr>)}</tbody></table></TableScroll>
      </section><ScoringPreview token={token} /></>}
      {tab===3&&<section className="panel kpi-card"><h2>Lịch sử cấu hình</h2><p>Chọn kỳ hoặc revision tiêu chí cụ thể. Lịch sử Review LOCKED thuộc UI-29, chưa mở trong màn hình này.</p>
        <Field label="Chọn nguồn lịch sử"><select defaultValue="" onChange={e=>{const [type,id]=e.target.value.split(":");if(id)void showHistory(type,Number(id));else setHistory(undefined);}}><option value="">Chọn nguồn</option>{data.cycles.items.map(c=><option key={"c"+c.id} value={"KPICycle:"+c.id}>Kỳ {c.code}</option>)}{data.definitions.items.map(d=><option key={"d"+d.id} value={"KPIDefinition:"+d.id}>{d.code} · revision {d.revision_no}</option>)}{data.policies.scoring.map(p=><option key={"s"+p.id} value={"KPIScoringPolicy:"+p.id}>Scoring {p.code} r{p.revision_no}</option>)}{data.policies.rating.map(p=><option key={"r"+p.id} value={"KPIRatingPolicy:"+p.id}>Rating {p.code} r{p.revision_no}</option>)}</select></Field>
      </section>}
      {detail&&<section className="panel kpi-card"><div className="kpi-actions"><h2>{detail.code}</h2><button className="button button-secondary" onClick={()=>setDetail(undefined)}>Đóng chi tiết</button></div>
        {"start_date" in detail?<><dl className="kpi-details"><dt>Thời gian</dt><dd>{detail.start_date} – {detail.end_date} · {detail.business_timezone}</dd><dt>Trạng thái</dt><dd>{label(detail.status)}</dd><dt>Hạn giao KPI</dt><dd>{localDeadline(detail.assignment_deadline)||"Chưa cấu hình"} (UTC+07)</dd><dt>Hạn tiến độ</dt><dd>{localDeadline(detail.progress_cutoff)||"Chưa cấu hình"} (UTC+07)</dd><dt>Hạn đánh giá</dt><dd>{localDeadline(detail.review_deadline)||"Chưa cấu hình"} (UTC+07)</dd></dl>
          {detail.finalizationBlockers?.map(b=><Alert key={b} type="info">{b}</Alert>)}<div className="kpi-actions">{detail.canManage&&detail.status==="DRAFT"&&<button className="button button-secondary" onClick={()=>setEditor({kind:"cycle",source:detail})}>Chỉnh cấu hình</button>}{detail.canManage&&nextCycleState(detail.status)&&<button className="button button-primary" onClick={()=>setEditor({kind:"transition",source:detail})}>Chuyển trạng thái</button>}<button className="button button-secondary" onClick={()=>void showHistory("KPICycle",detail.id)}>Xem lịch sử</button></div></>:<><p>{detail.name} · {label(detail.measurement_unit)} · {label(detail.scoring_method)} · {label(detail.aggregation_method)}</p><p>{detail.description||"Chưa có mô tả"}</p><p>Trọng số gợi ý: {detail.default_weight_pct??"Chưa cấu hình"} · {label(detail.system_source)}</p><p>Revision {detail.revision_no} · {label(detail.status)}</p><p>{metricState(detail.bindingStatus)}{detail.systemMetricBinding&&<> · {systemMetrics.find(m=>m.code===detail.systemMetricBinding?.metric_code)?.label} · {systemMetrics.find(m=>m.code===detail.systemMetricBinding?.metric_code)?.grain}</>}</p><div className="kpi-actions">{detail.canManage&&<button className="button button-primary" onClick={()=>setEditor({kind:"definition",source:detail})}>Tạo revision mới</button>}<button className="button button-secondary" onClick={()=>void showHistory("KPIDefinition",detail.id)}>Xem lịch sử</button></div><p>Các revision được giữ nguyên:</p>{detail.revisions?.map(d=><button key={d.id} className="button button-secondary" onClick={()=>void inspect("definition",d.id)}>r{d.revision_no} · {label(d.status)}</button>)}</>}
      </section>}
      {history&&<section className="panel kpi-card"><h2>Dấu vết thay đổi</h2>{history.length===0?<p>Chưa có sự kiện cấu hình do ứng dụng ghi nhận.</p>:history.map(h=><article key={h.id}><h3>{h.action} · {h.actor_username}</h3><p>{formatDateTime(h.occurred_at)} · {h.reason}</p><details><summary>Dữ liệu trước và sau</summary><pre>{h.before_data??"Tạo mới"}</pre><pre>{h.after_data}</pre></details></article>)}</section>}
    </>}
    </div>
    {editor&&data&&<ConfigEditor key={JSON.stringify(editor)} editor={editor} token={token} policies={data.policies} close={()=>setEditor(undefined)} done={reset} />}
  </div>;
}
function Field({label:caption,children}:{label:string;children:ReactNode}){return <label className="kpi-field"><span>{caption}</span>{children}</label>;}
function ConfigEditor({editor,token,policies,close,done}:{editor:Editor;token:string;policies:Policies;close:()=>void;done:()=>void}) {
  const [pending,setPending]=useState(false),[blocked,setBlocked]=useState(false),[error,setError]=useState("");const busy=useRef(false);const abort=useRef<AbortController|null>(null);
  const [selectedMonth,setSelectedMonth]=useState(editor.kind==="cycle"&&editor.source?`${editor.source.cycle_year}-${String(editor.source.cycle_month).padStart(2,"0")}`:"");
  const [systemMetric,setSystemMetric]=useState("");
  const metric=systemMetrics.find(m=>m.code===systemMetric);
  useEffect(()=>()=>abort.current?.abort(),[]);
  const dismiss=()=>{if(!pending){if(blocked)done();else close();}};
  async function submit(event:FormEvent<HTMLFormElement>){event.preventDefault();if(busy.current||blocked||readSession()?.accessToken!==token)return;
    const fields=Object.fromEntries(new FormData(event.currentTarget));const s=(name:string)=>String(fields[name]??"");
    let path:string,method="POST",body:unknown;
    if(editor.kind==="cycle") {const [year,month]=selectedMonth.split("-").map(Number);if(!monthBoundaries(year,month)){setError("Chọn tháng và năm hợp lệ.");return;}
      path="kpi-cycles"+(editor.source?"/"+editor.source.id:"");method=editor.source?"PUT":"POST";
      body={code:s("code"),year,month,assignmentDeadline:deadlineInstant(s("assignmentDeadline")),progressCutoff:deadlineInstant(s("progressCutoff")),reviewDeadline:deadlineInstant(s("reviewDeadline")),scoringPolicyId:Number(s("scoringPolicyId")),ratingPolicyId:Number(s("ratingPolicyId")),version:editor.source?.version??null,reason:s("reason")};
    } else if(editor.kind==="definition") {path="kpi-definitions"+(editor.source?`/${editor.source.id}/revisions`:"");body={code:s("code"),name:s("name"),description:s("description"),measurementUnit:metric?.unit??s("measurementUnit"),scoringMethod:s("scoringMethod"),aggregationMethod:metric?"SUM_VERIFIED_EVENTS":s("aggregationMethod"),systemSource:metric?.source??s("systemSource"),systemMetric:systemMetric||null,observationRule:metric?observationRule:null,defaultWeightPct:s("defaultWeightPct")||null,status:s("status"),expectedRevision:editor.source?.revision_no??0,reason:s("reason")};
    } else if(editor.kind==="transition"){path=`kpi-cycles/${editor.source.id}/transitions`;body={status:nextCycleState(editor.source.status),version:editor.source.version,reason:s("reason")};}
    else {path=`kpi-policies/${editor.policyKind}/${editor.source.id}/revisions`;body={expectedRevision:editor.source.revision_no,reason:s("reason")};}
    busy.current=true;setPending(true);setError("");const controller=new AbortController();abort.current=controller;
    try {await kpiApi(token,controller.signal).write(path,body,method);if(!controller.signal.aborted&&readSession()?.accessToken===token)done();}
    catch(e){if(!controller.signal.aborted&&readSession()?.accessToken===token){setError(errorMessage(e));const status=e instanceof ApiRequestError?e.status:0;setBlocked(needsReload(status)||status===401||status===403);}}
    finally{busy.current=false;if(!controller.signal.aborted&&readSession()?.accessToken===token)setPending(false);}
  }
  return <Modal title={editor.kind==="cycle"?"Cấu hình kỳ KPI":editor.kind==="definition"?"Revision tiêu chí KPI":editor.kind==="policy"?"Revision chính sách V1":"Chuyển trạng thái kỳ"} onClose={dismiss} containerClassName="kpi-modal"><form className="modal-form" onSubmit={submit} aria-busy={pending}>
    {error&&<Alert>{error}{blocked&&<p>Tải lại dữ liệu và kiểm tra kết quả trước khi tiếp tục.</p>}</Alert>}
    <fieldset disabled={pending||blocked}>
    {editor.kind==="cycle"&&<><Field label="Mã kỳ"><input name="code" required maxLength={50} defaultValue={editor.source?.code} /></Field><Field label="Tháng dương lịch"><input type="month" required min="0001-01" max="9998-12" value={selectedMonth} onChange={e=>setSelectedMonth(e.target.value)} /></Field><p>{monthBoundaries(...selectedMonth.split("-").map(Number) as [number,number])?.join(" – ")??"Chọn tháng để xem ngày bắt đầu và kết thúc."} · Asia/Ho_Chi_Minh</p>
      {([['assignmentDeadline','Hạn giao KPI','assignment_deadline'],['progressCutoff','Hạn tiến độ','progress_cutoff'],['reviewDeadline','Hạn đánh giá','review_deadline']] as const).map(([name,caption,key])=><Field key={name} label={caption+" (UTC+07)"}><input type="datetime-local" name={name} defaultValue={localDeadline(editor.source?.[key]??null)} /></Field>)}
      {([['scoringPolicyId','Chính sách điểm',policies.scoring,editor.source?.scoring_policy_id],['ratingPolicyId','Chính sách xếp loại',policies.rating,editor.source?.rating_policy_id]] as const).map(([name,caption,items,value])=><Field key={name} label={caption}><select name={name} required defaultValue={value??""}><option value="">Chọn phiên bản chính sách</option>{items.map(p=><option key={p.id} value={p.id}>{p.code} · revision {p.revision_no}</option>)}</select></Field>)}</>}
    {editor.kind==="definition"&&<><Field label="Mã tiêu chí"><input name="code" required maxLength={50} readOnly={!!editor.source} defaultValue={editor.source?.code} /></Field><Field label="Tên tiêu chí"><input name="name" required maxLength={150} defaultValue={editor.source?.name} /></Field><Field label="Mô tả"><textarea name="description" maxLength={2000} defaultValue={editor.source?.description??""} /></Field>
      <Field label="Metric hệ thống cho revision mới"><select name="systemMetric" value={systemMetric} onChange={e=>setSystemMetric(e.target.value)}><option value="">Chưa cấu hình metric</option>{systemMetrics.map(m=><option key={m.code} value={m.code}>{m.label}</option>)}</select></Field>
      {metric?<p role="status">{label(metric.source)} · {label(metric.unit)} · {metric.grain} · {metric.aggregate}. Quan sát hiệu lực assignment trong kỳ và thời gian làm việc. Nguồn phải đầy đủ, không lấy tiến độ tự báo cáo.</p>:<p>{metricState()}. Revision cũ được giữ nguyên; không tự gán metric.</p>}
      {([['measurementUnit','Đơn vị',units,editor.source?.measurement_unit],['scoringMethod','Phương pháp chấm',scoringMethods,editor.source?.scoring_method],['aggregationMethod','Tổng hợp',aggregations,editor.source?.aggregation_method],['systemSource','Nguồn hệ thống',sources,editor.source?.system_source],['status','Trạng thái',['ACTIVE','INACTIVE'],editor.source?.status]] as const).map(([name,caption,items,value])=><Field key={name} label={caption}>{metric&&["measurementUnit","aggregationMethod","systemSource"].includes(name)?<input readOnly value={label(name==="measurementUnit"?metric.unit:name==="aggregationMethod"?"SUM_VERIFIED_EVENTS":metric.source)}/>:<select name={name} required defaultValue={value??""}><option value="">Chọn giá trị</option>{items.map(v=><option key={v} value={v}>{label(v)}</option>)}</select>}</Field>)}
      <Field label="Trọng số gợi ý (%)"><input type="number" name="defaultWeightPct" min="0.000001" max="100" step="any" defaultValue={editor.source?.default_weight_pct??""} /></Field><p>Tạo bản mới; assignment và revision cũ được giữ nguyên.</p></>}
    {editor.kind==="transition"&&<p>{label(editor.source.status)} → {label(nextCycleState(editor.source.status)??"")}. Chốt kỳ cần nguồn scorecard đầy đủ; không có thao tác ép chốt.</p>}
    {editor.kind==="policy"&&<p>Tạo revision tiếp theo của {editor.source.code} từ r{editor.source.revision_no}. Giữ nguyên cap150%, ngưỡng và hệ số V1. Chọn revision mới rõ ràng khi cấu hình kỳ DRAFT; không tự đổi kỳ hoặc Review đã có.</p>}
    <Field label="Lý do"><textarea name="reason" required maxLength={2000} /></Field></fieldset>
    <div className="modal-footer"><button className="button button-secondary" type="button" disabled={pending} onClick={dismiss}>Hủy</button>{blocked?<button className="button button-primary" type="button" onClick={done}>Tải lại dữ liệu</button>:<button className="button button-primary" disabled={pending}>{pending?"Đang lưu…":"Lưu thay đổi"}</button>}</div>
  </form></Modal>;
}
