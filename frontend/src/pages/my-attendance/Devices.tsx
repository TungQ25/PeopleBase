import { useRef, useState } from "react";
import { Alert, Modal } from "../../components/Common";
import { useAuth } from "../../context/AuthContext";
import { ApiRequestError } from "../../api/client";
import { timestamp } from "../../utils/localDateTime";
import { clearRegistration, createDeviceKey, readCandidate, readCredential, readRegistration, saveCandidate, saveCredential, saveRegistration } from "./credential";
import { message, post, root, useData } from "./data";
import { label } from "./format";

export interface Device {id:number;employeeId:number;label:string;status:string;createdAt:string;activatedAt:string|null;revokedAt:string|null;proofReady:boolean}
export interface Change {id:number;employeeId:number;requesterId:number;oldDeviceId:number|null;newDeviceId:number;status:string;version:number;submittedAt:string|null;decidedAt:string|null}
export function Devices({revision,saved,companyNetwork,verifiedDeviceId,requestChange}:{
  revision:number;saved:(m:string)=>void;companyNetwork:string;verifiedDeviceId?:number|null;requestChange?:()=>void;
}) {
  const {account,can}=useAuth();
  const active=useData<Device[]>(root+"devices?status=ACTIVE&limit=1",revision);
  const changes=useData<Change[]>(can("attendance.create_device_change",["SELF"]) ? root+"device-change-requests?limit=20" : null,revision);
  const [modal,setModal]=useState<"register"|Change|null>(null);
  const [showHistory,setHistory]=useState(false);
  const candidate=readCandidate(account!.accountId,account!.employeeId!);
  const candidateRecord=useData<Device>(candidate ? root+`devices/${candidate.deviceId}` : null,revision);
  const current=active.data?.[0];
  const proof=readCredential(account!.accountId,account!.employeeId!,current?.id);
  const unfinished=changes.data?.find(c=>c.status==="DRAFT"||c.status==="PENDING");
  return <section className="panel ma-panel ma-today" aria-label="Thiết bị chấm công"><h2>Thiết bị chấm công</h2>
    {active.state ?? <><dl className="ma-today-facts">
      <dt>Thiết bị hiện hành</dt><dd>{current?.label ?? "Chưa có"}</dd>
      {current && <><dt>Trạng thái thiết bị</dt><dd>{label(current.status)}</dd></>}
      <dt>Trình duyệt này</dt><dd>{current && current.id === verifiedDeviceId
        ? "Đã xác thực" : proof ? "Đã lưu thông tin xác thực"
        : candidate ? "Có yêu cầu hoặc ứng viên đã đăng ký" : "Chưa có thông tin xác thực"}</dd>
      <dt>Mạng công ty</dt><dd>{companyNetwork}</dd>
    </dl>
      {candidate && candidate.deviceId!==current?.id && <p>Ứng viên trên trình duyệt này: {candidate.label} · {candidateRecord.data ? label(candidateRecord.data.status) : "Đang xác minh"}. Chưa được phép chấm công bằng ứng viên.</p>}
      <div className="ma-toolbar">{can("attendance.register_device",["SELF"]) && <button className="button button-secondary" disabled={!!unfinished || !!candidate && candidate.deviceId!==current?.id && candidateRecord.data?.status!=="REVOKED" && !readRegistration(account!.accountId,account!.employeeId!)} onClick={()=>setModal("register")}>{readRegistration(account!.accountId,account!.employeeId!) ? "Tiếp tục đăng ký trình duyệt" : "Đăng ký trình duyệt này"}</button>}
        {requestChange && <button className="button button-primary" onClick={requestChange}>Yêu cầu đổi thiết bị</button>}
      </div></>}
    {changes.state}
    {candidateRecord.state}
    {unfinished && <div><p>Đơn đổi thiết bị #{unfinished.id} · {label(unfinished.status)}. Thiết bị cũ giữ nguyên cho đến khi có quyết định hợp lệ.</p><button className="text-button" onClick={()=>setModal(unfinished)}>Xử lý đơn của tôi #{unfinished.id}</button></div>}
    <button className="text-button" onClick={()=>setHistory(!showHistory)}>{showHistory ? "Ẩn lịch sử thiết bị" : "Lịch sử thiết bị"}</button>
    {showHistory && <DeviceHistory revision={revision}/>}
    {modal==="register" && <RegisterDevice activeId={current?.id} saved={saved} close={()=>setModal(null)}/>}
    {modal && typeof modal==="object" && <DeviceCommand change={modal} saved={saved} close={()=>setModal(null)}/>}
  </section>;
}
async function registerCandidate(accountId:number,employeeId:number,activeId:number|undefined,deviceLabel:string) {
  const previous=readCandidate(accountId,employeeId);
  if(activeId && previous?.deviceId===activeId)saveCredential(accountId,employeeId,previous);
  const registration=readRegistration(accountId,employeeId) ??
    {requestKey:crypto.randomUUID(),label:deviceLabel,deviceKey:createDeviceKey()};
  // Persist before sending so a lost response can be retried with the same proof.
  saveRegistration(accountId,employeeId,registration);
  const device=await post<Device>(root+"devices",registration);
  saveCandidate(accountId,employeeId,{deviceId:device.id,key:registration.deviceKey,label:device.label});
  clearRegistration(accountId,employeeId);
  return device;
}
function RegisterDevice({activeId,saved,close}:{activeId?:number;saved:(m:string)=>void;close:()=>void}) {
  const {account}=useAuth();const a=account!.accountId,e=account!.employeeId!;
  const existing=readRegistration(a,e);
  const [busy,setBusy]=useState(false),[error,setError]=useState("");const lock=useRef(false);
  return <Modal title="Đăng ký trình duyệt chấm công" containerClassName="ma-dialog ma-form" onClose={()=>{if(!lock.current)close();}}>
    <form onSubmit={async event=>{event.preventDefault();if(lock.current)return;const f=new FormData(event.currentTarget);lock.current=true;setBusy(true);setError("");
      try {
        await registerCandidate(a,e,activeId,String(f.get("label")).trim());
        saved("Đã đăng ký ứng viên cho trình duyệt này. Cần gửi yêu cầu và chờ người có thẩm quyền duyệt để sử dụng.");close();
      } catch(error){setError(message(error));}
      finally{lock.current=false;setBusy(false);}
    }}><label>Tên thiết bị<input name="label" required maxLength={120} defaultValue={existing?.label??""} readOnly={!!existing} disabled={busy} onChange={event=>event.target.setCustomValidity(event.target.value.trim()?"":"Cần nhập tên thiết bị.")}/></label>
      <p>Thông tin xác thực được tạo ngẫu nhiên và lưu trong trình duyệt cho tài khoản này. Không sao chép thông tin giữa các trình duyệt. Đăng ký chưa kích hoạt thiết bị.</p>
      {error && <Alert>{error}</Alert>}<footer className="ma-toolbar"><button type="button" className="button button-secondary" disabled={busy} onClick={close}>Hủy</button><button className="button button-primary" disabled={busy}>{busy?"Đang đăng ký…":"Đăng ký ứng viên"}</button></footer>
    </form>
  </Modal>;
}
export function DeviceChangeRequest({revision,close,saved}:{
  revision:number;close:()=>void;saved:(m:string)=>void;
}) {
  const {account,can}=useAuth();
  const accountId=account!.accountId,employeeId=account!.employeeId!;
  const active=useData<Device[]>(root+"devices?status=ACTIVE&limit=1",revision);
  const changes=useData<Change[]>(root+"device-change-requests?limit=20",revision);
  const current=active.data?.[0];
  const local=readCandidate(accountId,employeeId);
  const candidateId=local && active.data && local.deviceId!==current?.id ? local.deviceId : null;
  const lookup=useData<Device>(candidateId ? root+`devices/${candidateId}` : null,revision);
  const candidate=lookup.data?.status==="PENDING" && lookup.data.proofReady ? lookup.data : undefined;
  const unfinished=changes.data?.find(c=>c.status==="DRAFT"||c.status==="PENDING");
  const matchingDraft=unfinished?.status==="DRAFT" && unfinished.newDeviceId===candidate?.id
    && unfinished.oldDeviceId===(current?.id ?? null) ? unfinished : undefined;
  const blocked=unfinished && !matchingDraft;
  const details=useData<{request:Change;reason:string}>(matchingDraft ? root+`device-change-requests/${matchingDraft.id}` : null,revision);
  const resume=details.data?.request.status==="DRAFT" ? details.data : undefined;
  const existingRegistration=readRegistration(accountId,employeeId);
  const canRegister=can("attendance.register_device",["SELF"]) && !!active.data && !!changes.data &&
    !unfinished && !candidate && (!candidateId || lookup.data?.status==="REVOKED");
  const disabled=!candidate || !changes.data || !!blocked || (!!matchingDraft && !resume);
  const [busy,setBusy]=useState<"register"|"submit">();
  const [error,setError]=useState("");
  const lock=useRef(false);
  const pending=useRef<{draftKey:string;submitKey:string;draft?:Change;reason:string}|null>(null);
  const [draft,setDraft]=useState<Change>();
  const [unconfirmed,setUnconfirmed]=useState(false);
  const [deviceLabel,setDeviceLabel]=useState(existingRegistration?.label ?? "");
  const [reason,setReason]=useState("");

  async function register() {
    if(lock.current || !canRegister)return;
    const name=deviceLabel.trim();
    if(!name) {setError("Cần nhập tên thiết bị.");return;}
    lock.current=true;
    setBusy("register");
    setError("");
    try {
      await registerCandidate(accountId,employeeId,current?.id,name);
    } catch(error) {
      setError(message(error));
    } finally {
      lock.current=false;
      setBusy(undefined);
    }
  }

  return <Modal title="Yêu cầu đổi thiết bị" containerClassName="ma-form ma-request-form" onClose={()=>{if(!lock.current)close();}}>
    <div className="ma-request-fields">
      {active.state}
      {changes.state}
      {lookup.state}
      {details.state}
      <form onSubmit={async event=>{
        event.preventDefault();
        if(lock.current || disabled || !candidate)return;
        const text=(resume?.reason ?? reason).trim();
        if(!text) {setError("Cần nhập lý do.");return;}
        if(!pending.current || (!pending.current.draft && pending.current.reason!==text))
          pending.current={draftKey:crypto.randomUUID(),submitKey:crypto.randomUUID(),draft:resume?.request,reason:text};
        const p=pending.current;
        lock.current=true;
        setBusy("submit");
        setError("");
        try {
          p.draft??=await post<Change>(root+"device-change-requests",
            {requestKey:p.draftKey,newDeviceId:candidate.id,reason:p.reason});
          setDraft(p.draft);
          const receipt=await post<Change>(`/api/attendance/device-change-requests/${p.draft.id}/commands`,
            {requestKey:p.submitKey,expectedVersion:p.draft.version,action:"SUBMIT",reason:p.reason});
          saved(`Đã gửi đơn đổi thiết bị #${receipt.id} · ${receipt.status==="PENDING" ? "Chờ duyệt" : label(receipt.status)}.`);
          close();
        } catch(error) {
          setUnconfirmed(error instanceof ApiRequestError && (error.status===0 || error.status>=500));
          setError(message(error));
        } finally {
          lock.current=false;
          setBusy(undefined);
        }
      }}>
        <label>Thiết bị hiện hành<input readOnly value={current ? `${current.label} · ${label(current.status)}` : active.data ? "Chưa có" : ""}/></label>
        {canRegister ? (
          <>
            <label>Thiết bị mới<input value={existingRegistration?.label ?? deviceLabel} maxLength={120}
              placeholder="Tên của thiết bị đang dùng"
              readOnly={!!existingRegistration} disabled={!!busy} onChange={event=>{setDeviceLabel(event.target.value);setError("");}}/></label>
            <button type="button" className="button button-secondary" disabled={!!busy} onClick={()=>void register()}>
              {busy==="register" ? "Đang đăng ký…" : existingRegistration ? "Tiếp tục đăng ký" : "Đăng ký ứng viên"}
            </button>
          </>
        ) : <label>Thiết bị mới<input readOnly value={candidate ? `${candidate.label} · Chờ duyệt kích hoạt` : "Chưa có ứng viên đủ điều kiện"}/></label>}
        <label>Lý do<textarea required maxLength={2000} rows={3} disabled={!!busy || !!blocked}
          readOnly={!!resume || !!draft || unconfirmed} value={resume?.reason ?? reason} onChange={event=>{setReason(event.target.value);setError("");}}/></label>
        <p>Yêu cầu được duyệt một bước. Thiết bị hiện hành tiếp tục hoạt động trong khi chờ duyệt.</p>
        {blocked && <Alert type="warning">Đơn #{unfinished.id} · {label(unfinished.status)}. Cần xử lý đơn hiện có trước khi tạo đơn mới.</Alert>}
        {!canRegister && !candidate && !blocked && !lookup.state && active.data && changes.data &&
          <p>Mở biểu mẫu bằng trình duyệt đã đăng ký ứng viên để gửi yêu cầu.</p>}
        {(draft || matchingDraft) && <Alert type="info">Có thể tiếp tục gửi bản nháp #{draft?.id ?? matchingDraft?.id} tại đây.</Alert>}
        {unconfirmed && <p>Chưa nhận được xác nhận. Gửi lại sẽ dùng cùng mã yêu cầu.</p>}
        {error && <Alert>{error}</Alert>}
        <footer className="ma-toolbar">
          <button data-cancel type="button" className="button button-secondary" disabled={!!busy} onClick={close}>Hủy</button>
          <button className="button button-primary" disabled={!!busy || disabled}>{busy==="submit" ? "Đang gửi…" : "Gửi yêu cầu đổi"}</button>
        </footer>
      </form>
    </div>
  </Modal>;
}
export function DeviceCommand({change,saved,close}:{change:Change;saved:(m:string)=>void;close:()=>void}) {
  const [action,setAction]=useState(change.status==="DRAFT"?"SUBMIT":"CANCEL");
  const [busy,setBusy]=useState(false),[error,setError]=useState("");const lock=useRef(false);
  const pending=useRef<{signature:string;key:string}|null>(null);
  return <Modal title={`Đơn đổi thiết bị #${change.id}`} containerClassName="ma-dialog ma-form" onClose={()=>{if(!lock.current)close();}}>
    <p>Trạng thái: {label(change.status)}. Không có thao tác duyệt trên trang cá nhân.</p>
    <form onSubmit={async event=>{event.preventDefault();if(lock.current)return;
      const body={expectedVersion:change.version,action,reason:String(new FormData(event.currentTarget).get("reason")).trim()};const signature=JSON.stringify(body);
      if(pending.current?.signature!==signature)pending.current={signature,key:crypto.randomUUID()};lock.current=true;setBusy(true);setError("");
      try{const receipt=await post<Change>(`/api/attendance/device-change-requests/${change.id}/commands`,{...body,requestKey:pending.current!.key});saved(`Đơn #${receipt.id} · ${label(receipt.status)}.`);close();}
      catch(error){setError(message(error));}finally{lock.current=false;setBusy(false);}
    }}><fieldset disabled={busy}><label>Thao tác<select value={action} onChange={event=>setAction(event.target.value)}>{change.status==="DRAFT"&&<option value="SUBMIT">Gửi đơn nháp</option>}<option value="CANCEL">Hủy đơn</option></select></label>
      <label>Lý do<textarea name="reason" required maxLength={2000} rows={3} onChange={event=>event.target.setCustomValidity(event.target.value.trim()?"":"Cần nhập lý do.")}/></label></fieldset>
      {error&&<Alert>{error}</Alert>}<footer className="ma-toolbar"><button type="button" className="button button-secondary" disabled={busy} onClick={close}>Đóng</button><button className="button button-primary" disabled={busy}>{busy?"Đang xử lý…":"Xác nhận thao tác"}</button></footer></form>
  </Modal>;
}
function DeviceHistory({revision}:{revision:number}) {
  const [cursors,setCursors]=useState<(number|undefined)[]>([undefined]);const before=cursors.at(-1);
  const list=useData<Device[]>(root+"devices?limit=10"+(before?`&beforeId=${before}`:""),revision);
  return <>{list.state??<>{list.data?.map(d=><p key={d.id}>{d.label} · {label(d.status)} · {timestamp(d.createdAt)}</p>)}
    <div className="ma-toolbar"><button className="text-button" disabled={cursors.length===1} onClick={()=>setCursors(c=>c.slice(0,-1))}>Thiết bị trước</button><button className="text-button" disabled={list.data?.length!==10} onClick={()=>setCursors(c=>[...c,list.data!.at(-1)!.id])}>Thiết bị tiếp</button></div></>}</>;
}
