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
    }catch(failure){setError(errorMessage(failure));if(failure instanceof ApiRequestError)setFields(failure.fieldErrors);}
    finally{setBusy(false);}
  }
  return <Modal title={team?"Edit Team":"Add Team"} description={department.name} onClose={()=>!busy&&onClose()}>
    <form className="modal-form" onSubmit={save}>
      <div className="form-grid">
        <label className="field-full"><span>Team Code <b>*</b></span><input aria-label="Team Code" value={code} onChange={e=>setCode(e.target.value)} readOnly={!!team} required maxLength={50} autoFocus={!team}/><small>Unique within this department. Cannot be changed after creation.</small>{fields.code&&<small className="field-error">{fields.code}</small>}</label>
        <label className="field-full"><span>Team Name <b>*</b></span><input aria-label="Team Name" value={name} onChange={e=>setName(e.target.value)} required maxLength={150} autoFocus={!!team}/>{fields.name&&<small className="field-error">{fields.name}</small>}</label>
        <label className="field-full"><span>Description</span><textarea aria-label="Team Description" value={description} onChange={e=>setDescription(e.target.value)} maxLength={2000} rows={3}/>{fields.description&&<small className="field-error">{fields.description}</small>}</label>
        <label className="field-full"><span>Department</span><input readOnly value={department.name+" · "+department.code}/></label>
        <label><span>Team Manager</span><input readOnly value={team?team.manager.name??(team.manager.state==="UNASSIGNED"?"Unassigned":"Not available"):"Unassigned"}/></label>
        <label><span>Status</span><input readOnly value={!team||team.active?"Active":"Inactive"}/></label>
      </div>
      <p className="muted">Department, manager and status are read-only in this form.</p>
      {error&&<Alert>{error}</Alert>}
      <div className="modal-footer"><button type="button" className="button button-secondary" disabled={busy} onClick={onClose}>Cancel</button><button className="button button-primary" disabled={busy}>{busy?"Saving…":team?"Save Team":"Create Team"}</button></div>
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
  return <Modal title={"Deactivate "+(check?.name??"record")} description="History and relationships will be preserved. No records will be transferred or deactivated automatically." onClose={()=>!busy&&onClose()}>
    <form className="modal-form" onSubmit={submit}>
      {loading?<LoadingState label="Checking dependencies…"/>:check&&<>
        <dl className="org-information">
          {check.kind==="DEPARTMENT"&&<div><dt>Active Teams</dt><dd>{check.activeTeams}</dd></div>}
          <div><dt>Current Employee Assignments</dt><dd>{check.currentEmployees}</dd></div><div><dt>Future Employee Assignments</dt><dd>{check.futureEmployees}</dd></div>
          {check.kind!=="POSITION"&&<><div><dt>Current Manager Assignments</dt><dd>{check.currentManagers}</dd></div><div><dt>Future Manager Assignments</dt><dd>{check.futureManagers}</dd></div></>}
        </dl>
        {!check.allowed&&<Alert type="warning">{check.active?"Deactivation is blocked by the dependencies listed above.":"This record is already inactive."}</Alert>}
        <label><span>Reason <b>*</b></span><textarea aria-label="Deactivation reason" value={reason} onChange={e=>setReason(e.target.value)} maxLength={2000} required rows={3} disabled={!check.allowed||busy}/></label>
        <label className="org-confirm"><input type="checkbox" checked={confirmed} onChange={e=>setConfirmed(e.target.checked)} disabled={!check.allowed||busy}/>I confirm deactivation of {check.name}.</label>
      </>}
      {error&&<Alert>{error}</Alert>}
      <div className="modal-footer"><button type="button" className="button button-secondary" disabled={busy} onClick={onClose}>Cancel</button><button type="button" className="button button-secondary" disabled={busy||loading} onClick={()=>void load()}>Refresh checks</button><button className="button button-primary" disabled={loading||busy||!check?.allowed||!confirmed||!reason.trim()}>{busy?"Deactivating…":"Deactivate"}</button></div>
    </form>
  </Modal>;
}
