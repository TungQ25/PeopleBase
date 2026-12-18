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
  return <Modal title="Đề nghị bổ sung chấm công" containerClassName="ma-form ma-request-form" onClose={() => {if(!lock.current)close();}}>
    <div className="ma-request-fields">
      <label>Ngày công<DateTimeField defaultValue={initialDate} required disabled={busy} onValue={setDate}/></label>
      {options.state}
      <MissingEditor key={workDate + Boolean(options.data)} options={options.data} initialShiftId={initialShiftId}
        close={close} saved={saved} submitting={value=>{lock.current=value;setBusy(value);}} />
    </div>
  </Modal>;
}
function MissingEditor({options,initialShiftId,close,saved,submitting}:{options?:Options;initialShiftId?:number|null;close:()=>void;saved:(m:string)=>void;submitting:(busy:boolean)=>void}) {
  const shifts=options?.shifts ?? [];
  const [shiftId,setShift]=useState(String(shifts.find(s=>s.scheduledShiftId===initialShiftId)?.scheduledShiftId
    ?? shifts.find(s=>s.events.some(e=>e.available))?.scheduledShiftId ?? ""));
  const shift=shifts.find(s=>s.scheduledShiftId===Number(shiftId));
  const [event,setEvent]=useState("");
  const events=shift?.events.filter(e=>e.available) ?? [];
  const activeEvent=event || events[0]?.eventType || "";
  const window=shift && activeEvent && (activeEvent==="CHECK_IN"
    ? {from:shift.checkinFrom,to:shift.checkinTo}
    : {from:shift.checkoutFrom,to:shift.checkoutTo});
  const [busy,setBusy]=useState(false),[error,setError]=useState("");
  const pending=useRef<{payload:string;key:string}|null>(null);
  const lock=useRef(false);
  const eligible=options?.blockers.length===0 && !!options.utcOffset && !!window;
  return <form onSubmit={async e=>{
    e.preventDefault();
    if(lock.current||!options||!eligible||!window)return;
    const f=new FormData(e.currentTarget);
    const proposedTime=String(f.get("proposedTime"));
    const reason=String(f.get("reason")).trim();
    if(!reason) {setError("Cần nhập lý do.");return;}
    let proposedEventAt:string;
    try{
      proposedEventAt=proposedInstant(options.workDate,proposedTime,options.utcOffset ?? "");
      const hhmmss=proposedTime + ":00";
      const from=window.from.length===5 ? window.from + ":00" : window.from;
      const to=window.to.length===5 ? window.to + ":00" : window.to;
      if(hhmmss<from || hhmmss>to)
        throw new Error("Giờ đề nghị nằm ngoài cửa sổ chấm công của lượt đã chọn.");
    }
    catch(error){setError(message(error));return;}
    const body={scheduledShiftId:Number(shiftId),eventType:activeEvent,proposedEventAt,reason,sourceCorrectionId:options.sourceCorrectionId};
    const payload=JSON.stringify(body);
    if(!pending.current||pending.current.payload!==payload)pending.current={payload,key:crypto.randomUUID()};
    lock.current=true;setBusy(true);submitting(true);setError("");
    try {
      const receipt=await post<{requestId:number;status:string}>("/api/attendance/missing-requests",{...body,requestKey:pending.current.key});
      saved(`Đã gửi đơn bổ sung chấm công #${receipt.requestId} · ${receipt.status==="PENDING" ? "Chờ duyệt" : label(receipt.status)}.`);close();
    } catch(error){setError(message(error));}
    finally{lock.current=false;setBusy(false);submitting(false);}
  }}>
    <fieldset disabled={busy} onChange={()=>setError("")}>
      <label>Ca làm việc<select value={shiftId} required disabled={!shifts.length} onChange={e=>{setShift(e.target.value);setEvent("");}}>
        <option value="" disabled>Chọn ca đã lưu</option>
        {shifts.map(s=><option key={s.scheduledShiftId} value={s.scheduledShiftId}>{label(s.slot)} · {time(s.startTime)}–{time(s.endTime)}</option>)}
      </select></label>
      <label>Lượt cần bổ sung<select required disabled={!events.length} value={activeEvent} onChange={e=>setEvent(e.target.value)}>
        {shift?.events.map(e=><option key={e.eventType} disabled={!e.available} value={e.eventType}>{label(e.eventType)}{e.available ? "" : " · Không đủ điều kiện"}</option>)}
        {!events.length && <option value="">Chưa có lượt phù hợp</option>}
      </select></label>
      {shift?.events.filter(e=>!e.available).map(e=><p key={e.eventType}>{label(e.eventType)} · {e.reason}</p>)}
      <label>Giờ đề nghị<DateTimeField key={shiftId+activeEvent} name="proposedTime" kind="time" required disabled={!eligible}/></label>
      {window && <p>Cửa sổ hợp lệ {time(window.from)}–{time(window.to)} · {options?.timezone}</p>}
      <label>Lý do<textarea name="reason" required rows={3} maxLength={2000} onChange={e=>e.target.setCustomValidity(e.target.value.trim()?"":"Cần nhập lý do.")}/></label>
    </fieldset>
    {options?.cutoffDate && <p>Hạn gửi đến hết ngày {date(options.cutoffDate)}. Kỳ đã chốt cần được mở lại trước khi áp dụng đơn đã duyệt.</p>}
    {options?.blockers.map(b=><Alert key={b} type="warning">{b}</Alert>)}
    {error && <Alert>{error}</Alert>}
    <footer className="ma-toolbar"><button data-cancel type="button" className="button button-secondary" disabled={busy} onClick={close}>Hủy</button><button className="button button-primary" disabled={busy||!eligible}>{busy?"Đang gửi…":"Gửi đề nghị"}</button></footer>
  </form>;
}
