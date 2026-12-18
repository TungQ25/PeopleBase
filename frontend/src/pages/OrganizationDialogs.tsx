import { vi } from "../locale/vi.ts";
import {useCallback,useEffect,useState} from "react";
import type {FormEvent} from "react";
import {organizationApi} from "../api/peoplebase";
import {ApiRequestError,errorMessage} from "../api/client";
import {Alert,LoadingState,Modal} from "../components/Common";
import type {Department,OrganizationTeam,OrganizationDeactivationCheck} from "../types";

function useDialogKeyboard(close:()=>void,busy:boolean) {
  useEffect(()=>{
    const handler=(event:KeyboardEvent)=>{
      if(event.key==="Escape"&&!busy)close();
      if(event.key!=="Tab")return;
      const controls=Array.from(document.querySelectorAll<HTMLElement>('[role="dialog"] button:not(:disabled),[role="dialog"] input:not(:disabled),[role="dialog"] textarea:not(:disabled)')).filter(e=>e.offsetParent!==null);
      const first=controls[0],last=controls[controls.length-1];
      if(event.shiftKey&&document.activeElement===first){event.preventDefault();last?.focus();}
      if(!event.shiftKey&&document.activeElement===last){event.preventDefault();first?.focus();}
    };
    document.addEventListener("keydown",handler);return()=>document.removeEventListener("keydown",handler);
  },[close,busy]);
}

export function TeamFormDialog({department,team,onClose,onSuccess}:{department:Department;team?:OrganizationTeam;onClose:()=>void;onSuccess:()=>void}) {
  const [code,setCode]=useState(team?.code??""),[name,setName]=useState(team?.name??""),[description,setDescription]=useState(team?.description??"");
  const [busy,setBusy]=useState(false),[error,setError]=useState(""),[fields,setFields]=useState<Record<string,string>>({});
  useDialogKeyboard(onClose,busy);
  async function save(event:FormEvent){
    event.preventDefault();setBusy(true);setError("");setFields({});
    try{
      const data={name,description:description.trim()||null};
      if(team)await organizationApi.updateTeam(department.id,team.id,data,team.revision);
      else await organizationApi.createTeam(department.id,{...data,code},department.revision);
      onSuccess();
    }catch(failure){setError(errorMessage(failure));if(failure instanceof ApiRequestError)setFields(failure.fieldMessages);}
    finally{setBusy(false);}
  }
  return <Modal title={team?vi.people.editTeam:vi.people.addTeam} description={department.name} onClose={()=>!busy&&onClose()}>
    <form className="modal-form" onSubmit={save}>
      <div className="form-grid">
        <label className="field-full"><span>{vi.people.teamCode} <b>*</b></span><input name="code" aria-label={vi.people.teamCode} value={code} onChange={e=>setCode(e.target.value)} readOnly={!!team} required maxLength={50} autoFocus={!team}/><small>Mã phải duy nhất trong phòng ban và không thể thay đổi sau khi tạo.</small>{fields.code&&<small className="field-error">{fields.code}</small>}</label>
        <label className="field-full"><span>{vi.people.teamName} <b>*</b></span><input name="name" aria-label={vi.people.teamName} value={name} onChange={e=>setName(e.target.value)} required maxLength={150} autoFocus={!!team}/>{fields.name&&<small className="field-error">{fields.name}</small>}</label>
        <label className="field-full"><span>{vi.common.description}</span><textarea name="description" aria-label="Mô tả nhóm" value={description} onChange={e=>setDescription(e.target.value)} maxLength={2000} rows={3}/>{fields.description&&<small className="field-error">{fields.description}</small>}</label>
        <label className="field-full"><span>{vi.people.departments}</span><input readOnly value={department.name+" · "+department.code}/></label>
        <label><span>{vi.access.teamManager}</span><input readOnly value={team?team.manager.name??(team.manager.state==="UNASSIGNED"?vi.people.unassigned:vi.people.notAvailable):vi.people.unassigned}/></label>
        <label><span>{vi.common.status}</span><input readOnly value={!team||team.active?vi.common.active:vi.common.inactive}/></label>
      </div>
      <p className="muted">Bạn chỉ có thể xem phòng ban, quản lý và trạng thái trong biểu mẫu này.</p>
      {error&&<Alert>{error}</Alert>}
      <div className="modal-footer"><button type="button" className="button button-secondary" disabled={busy} onClick={onClose}>{vi.common.cancel}</button><button className="button button-primary" disabled={busy}>{busy?vi.common.saving:team?"Lưu nhóm":vi.people.addTeam}</button></div>
    </form>
  </Modal>;
}

export function DeactivationDialog({path,onClose,onSuccess}:{path:string;onClose:()=>void;onSuccess:()=>void}) {
  const [check,setCheck]=useState<OrganizationDeactivationCheck|null>(null),[loading,setLoading]=useState(true),[busy,setBusy]=useState(false);
  const [reason,setReason]=useState(""),[confirmed,setConfirmed]=useState(false),[error,setError]=useState("");
  useDialogKeyboard(onClose,busy);
  const load=useCallback(async()=>{setLoading(true);setError("");setConfirmed(false);try{setCheck(await organizationApi.deactivationCheck(path));}catch(failure){setError(errorMessage(failure));}finally{setLoading(false);}},[path]);
  useEffect(()=>{
    // Load live dependency checks when this dialog is opened.
    // eslint-disable-next-line react-hooks/set-state-in-effect
    void load();
  },[load]);
  async function submit(event:FormEvent){event.preventDefault();if(!check||!confirmed||!check.allowed)return;setBusy(true);setError("");try{await organizationApi.deactivate(path,reason,check.revision);onSuccess();}catch(failure){setError(errorMessage(failure));}finally{setBusy(false);}}
  return <Modal title={"Ngừng hoạt động "+(check?.name??"bản ghi")} description="Lịch sử và các mối quan hệ sẽ được giữ nguyên. Hệ thống không tự động điều chuyển hay ngừng hoạt động bản ghi nào khác." onClose={()=>!busy&&onClose()}>
    <form className="modal-form" onSubmit={submit}>
      {loading?<LoadingState label="Đang kiểm tra các ràng buộc…"/>:check&&<>
        <dl className="org-information">
          {check.kind==="DEPARTMENT"&&<div><dt>Nhóm đang hoạt động</dt><dd>{check.activeTeams}</dd></div>}
          <div><dt>Phân công nhân viên hiện tại</dt><dd>{check.currentEmployees}</dd></div><div><dt>Phân công nhân viên trong tương lai</dt><dd>{check.futureEmployees}</dd></div>
          {check.kind!=="POSITION"&&<><div><dt>Nhiệm kỳ quản lý hiện tại</dt><dd>{check.currentManagers}</dd></div><div><dt>Nhiệm kỳ quản lý trong tương lai</dt><dd>{check.futureManagers}</dd></div></>}
          {check.kind!=="POSITION"&&<div><dt>Đề xuất đã duyệt chưa áp dụng</dt><dd>{check.approvedChanges}</dd></div>}
        </dl>
        {!check.allowed&&<Alert type="warning">{check.active?"Chưa thể ngừng hoạt động vì còn các ràng buộc nêu trên.":"Bản ghi này đã ngừng hoạt động."}</Alert>}
        <label><span>{vi.common.reason} <b>*</b></span><textarea name="reason" aria-label="Lý do ngừng hoạt động" value={reason} onChange={e=>setReason(e.target.value)} maxLength={2000} required rows={3} disabled={!check.allowed||busy}/></label>
        <label className="org-confirm"><input type="checkbox" checked={confirmed} onChange={e=>setConfirmed(e.target.checked)} disabled={!check.allowed||busy}/>Tôi xác nhận ngừng hoạt động {check.name}.</label>
      </>}
      {error&&<Alert>{error}</Alert>}
      <div className="modal-footer"><button type="button" className="button button-secondary" disabled={busy} onClick={onClose}>{vi.common.cancel}</button><button type="button" className="button button-secondary" disabled={busy||loading} onClick={()=>void load()}>Kiểm tra lại</button><button className="button button-primary" disabled={loading||busy||!check?.allowed||!confirmed||!reason.trim()}>{busy?"Đang ngừng hoạt động…":vi.common.deactivate}</button></div>
    </form>
  </Modal>;
}
