import { useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";
import { request, errorMessage } from "../../api/client";
import { readSession } from "../../api/session";
import { Alert, Modal } from "../../components/Common";
import { kpiLabels, scoringMethods } from "./foundationModel";

export function ScoringPreview({token}:{token:string}) {
  const [open,setOpen]=useState(false);
  const [method,setMethod]=useState("HIGHER_IS_BETTER"),[pending,setPending]=useState(false);
  const [result,setResult]=useState<{completion:string;rounded:string;rating:string}>(),[error,setError]=useState("");
  const controller=useRef<AbortController|null>(null);
  useEffect(()=>()=>controller.current?.abort(),[]);
  async function submit(event:FormEvent<HTMLFormElement>) {
    event.preventDefault();if(pending||readSession()?.accessToken!==token)return;
    const form=new FormData(event.currentTarget);const numeric=(name:string)=>form.get(name)?String(form.get(name)):null;
    const body={method,target:numeric("target"),actual:numeric("actual"),manualScore:numeric("manualScore"),achieved:form.get("achieved")==="true"?true:form.get("achieved")==="false"?false:null};
    const abort=new AbortController();controller.current=abort;setPending(true);setResult(undefined);setError("");
    try {const value=await request<{completion:string;rounded:string;rating:string}>("/api/kpi-policies/preview",{method:"POST",body:JSON.stringify(body),accessToken:token,signal:abort.signal,cache:"no-store"});
      if(!abort.signal.aborted&&readSession()?.accessToken===token)setResult(value);
    }catch(e){if(!abort.signal.aborted&&readSession()?.accessToken===token)setError(errorMessage(e));}
    finally{if(!abort.signal.aborted&&readSession()?.accessToken===token)setPending(false);}
  }
  return <><button className="button button-secondary" onClick={()=>{setOpen(true);setResult(undefined);setError("");}}>Xem thử công thức</button>{open&&<Modal title="Xem thử công thức" onClose={()=>{if(!pending)setOpen(false);}} containerClassName="kpi-modal"><div className="modal-form"><p>Ví dụ tham chiếu cho một KPI. Không xác minh số thực đạt hoặc minh chứng, không ghi kết quả đánh giá và không tính thưởng.</p>
    <form className="kpi-preview" onSubmit={submit}><fieldset disabled={pending}>
      <label className="kpi-field">Phương pháp<select value={method} onChange={e=>{setMethod(e.target.value);setResult(undefined);setError("");}}>{scoringMethods.map(m=><option key={m} value={m}>{kpiLabels[m]}</option>)}</select></label>
      {["HIGHER_IS_BETTER","LOWER_IS_BETTER"].includes(method)&&<><label className="kpi-field">Mục tiêu<input name="target" type="number" step="any" min="0" required /></label><label className="kpi-field">Số thực đạt giả định<input name="actual" type="number" step="any" min="0" required /></label></>}
      {method==="BINARY"&&<label className="kpi-field">Kết quả giả định<select name="achieved" required defaultValue=""><option value="">Chọn kết quả</option><option value="true">Đạt</option><option value="false">Không đạt</option></select></label>}
      {method==="MANUAL"&&<label className="kpi-field">Điểm giả định<input name="manualScore" type="number" min="0" max="150" step="any" required /></label>}
      <button className="button button-secondary" disabled={pending}>{pending?"Đang tính…":"Xem thử"}</button>
    </fieldset></form>{error&&<Alert>{error}</Alert>}{result&&<Alert type="info">Mức hoàn thành: {result.completion}%. Làm tròn điểm cuối giả định: {result.rounded}% · Xếp loại {result.rating}.</Alert>}
    <div className="modal-footer"><button type="button" className="button button-secondary" disabled={pending} onClick={()=>setOpen(false)}>Đóng ví dụ</button></div>
  </div></Modal>}</>;
}
