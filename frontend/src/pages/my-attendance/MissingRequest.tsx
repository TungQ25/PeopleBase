import { useRef, useState } from "react";
import { Alert, Modal } from "../../components/Common";
import { DateTimeField } from "../../components/DateTimeField";
import { date, label, time, proposedInstant } from "./format";
import { message, post, root, useData } from "./data";

interface MissingShift { scheduledShiftId:number;slot:string;startTime:string;endTime:string;checkinFrom:string;checkinTo:string;checkoutFrom:string;checkoutTo:string;events:{eventType:string;available:boolean;reason:string|null}[] }
interface Options {workDate:string;timezone:string|null;utcOffset:string|null;cutoffDate:string|null;sourceCorrectionId:number|null;blockers:string[];shifts:MissingShift[]}
export function MissingRequest({initialDate,initialShiftId,close,saved}:{initialDate:string;initialShiftId?:number|null;close:()=>void;saved:(message:string)=>void}) {
  const [workDate,setDate]=useState(initialDate),[busy,setBusy]=useState(false);
  const lock=useRef(false);
  const options=useData<Options>(workDate ? root+"missing-options?"+new URLSearchParams({workDate}) : null);
  return <Modal title="Đề nghị bổ sung chấm công" containerClassName="ma-dialog ma-form" onClose={() => {if(!lock.current)close();}}>
    <label>Ngày công<DateTimeField defaultValue={initialDate} required disabled={busy} onValue={setDate}/></label>
    {options.state ?? (options.data && <MissingEditor key={workDate} options={options.data} initialShiftId={initialShiftId} close={close} saved={saved} submitting={value=>{lock.current=value;setBusy(value);}} />)}
  </Modal>;
}
function MissingEditor({options,initialShiftId,close,saved,submitting}:{options:Options;initialShiftId?:number|null;close:()=>void;saved:(m:string)=>void;submitting:(busy:boolean)=>void}) {
  const [shiftId,setShift]=useState(String(options.shifts.find(s=>s.scheduledShiftId===initialShiftId)?.scheduledShiftId ?? options.shifts[0]?.scheduledShiftId ?? ""));
  const shift=options.shifts.find(s=>s.scheduledShiftId===Number(shiftId));
  const [event,setEvent]=useState("");
  const activeEvent=shift?.events.find(e=>e.available && e.eventType===event)?.eventType ?? shift?.events.find(e=>e.available)?.eventType ?? "";
  const [busy,setBusy]=useState(false),[error,setError]=useState("");
  const pending=useRef<{payload:string;key:string}|null>(null);
  const lock=useRef(false);
  const eligible=options.blockers.length===0 && !!activeEvent;
  return <form onSubmit={async e=>{
    e.preventDefault();if(lock.current||!eligible)return;
    const f=new FormData(e.currentTarget);
    const proposedTime=String(f.get("proposedTime"));
    let proposedEventAt:string;
    try{proposedEventAt=proposedInstant(options.workDate,proposedTime,options.utcOffset ?? "");}
    catch(error){setError(message(error));return;}
    const body={scheduledShiftId:Number(shiftId),eventType:activeEvent,proposedEventAt,reason:String(f.get("reason")).trim(),sourceCorrectionId:options.sourceCorrectionId};
    const payload=JSON.stringify(body);
    if(!pending.current||pending.current.payload!==payload)pending.current={payload,key:crypto.randomUUID()};
    lock.current=true;setBusy(true);submitting(true);setError("");
    try {
      const receipt=await post<{requestId:number;status:string}>("/api/attendance/missing-requests",{...body,requestKey:pending.current.key});
      saved(`Đã gửi đơn #${receipt.requestId} · ${label(receipt.status)}. Đơn được duyệt và áp dụng là hai bước riêng.`);close();
    } catch(error){setError(message(error));}
    finally{lock.current=false;setBusy(false);submitting(false);}
  }}>
    <fieldset disabled={busy}>
      <label>Ca làm việc<select value={shiftId} required onChange={e=>{setShift(e.target.value);setEvent("");}}><option value="">Chọn ca đã lưu</option>{options.shifts.map(s=><option key={s.scheduledShiftId} value={s.scheduledShiftId}>{label(s.slot)} · {time(s.startTime)}–{time(s.endTime)}</option>)}</select></label>
      <label>Lượt cần bổ sung<select required value={activeEvent} onChange={e=>setEvent(e.target.value)}><option value="">Chưa có lượt phù hợp</option>{shift?.events.filter(e=>e.available).map(e=><option key={e.eventType} value={e.eventType}>{label(e.eventType)}</option>)}</select></label>
      {shift?.events.filter(e=>!e.available).map(e=><p key={e.eventType}>{label(e.eventType)}: {e.reason}</p>)}
      <label>Giờ đề nghị<DateTimeField key={shiftId+activeEvent} name="proposedTime" kind="time" required defaultValue={shift ? time(activeEvent==="CHECK_IN" ? shift.startTime : shift.endTime) : ""}/></label>
      {shift && activeEvent && <p>Cửa sổ hợp lệ: {activeEvent==="CHECK_IN" ? `${time(shift.checkinFrom)}–${time(shift.checkinTo)}` : `${time(shift.checkoutFrom)}–${time(shift.checkoutTo)}`} · {options.timezone}</p>}
      <label>Lý do<textarea name="reason" required rows={1} placeholder="Mô tả lý do thiếu lượt chấm công" maxLength={2000} onChange={e=>e.target.setCustomValidity(e.target.value.trim()?"":"Cần nhập lý do.")}/></label>
    </fieldset>
    <p>Hạn gửi theo cấu hình: {date(options.cutoffDate)}. Kỳ đã chốt vẫn tiếp nhận đơn đủ điều kiện; việc áp dụng cần người có thẩm quyền mở lại kỳ.</p>
    {options.blockers.map((b,i)=><Alert key={i} type="warning">{b}</Alert>)}
    {error && <Alert>{error}</Alert>}
    <footer className="ma-toolbar"><button data-cancel type="button" className="button button-secondary" disabled={busy} onClick={close}>Hủy</button><button className="button button-primary" disabled={busy||!eligible}>{busy?"Đang gửi…":"Gửi đề nghị"}</button></footer>
  </form>;
}
