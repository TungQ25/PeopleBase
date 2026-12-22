import type { EmployeeStatus } from "../types";
import { request } from "./client";

export type State = "DRAFT" | "PENDING" | "APPROVED" | "COMPLETED" | "CANCELLED" | "REJECTED";
export type Phase = "NONE" | "UPCOMING" | "DUE" | "EXPIRED" | "ACTIVE" | "RETURN_DUE" | "RETURN_OVERDUE" | "RETURNED" | "ENDED_BY_RESIGNATION" | "INCONSISTENT";
export type Action = "edit" | "submit" | "cancel" | "approve" | "reject" | "reroute" | "apply" | "return" | "early-return" | "recover" | "record-issue";
interface Person { employeeId:number; employeeCode:string; fullName:string; employeeStatus:EmployeeStatus; department:string|null; team:string|null }
interface Range { startDate:string; endDate:string; actualEndDate:string|null; returnDate:string|null; phase:Phase }
export interface Entry extends Range {
  id:number; code:string; employee:Person; status:State; step:string|null; version:number; blocked:boolean;
}
interface Period extends Range { requestId:number; appliedAt:string|null; endedAt:string|null }
interface History {
  approvals:{number:number; code:string; status:string; actorId:number|null; decision:string|null; decidedAt:string|null; reason:string|null}[];
  routing:{step:number; originalActor:number|null; assignedActor:number|null; routedBy:number; reason:string; at:string}[];
  issues:{code:string; state:string; blocking:boolean; createdAt:string; resolvedAt:string|null}[];
  createdAt:string; submittedAt:string|null; cancelledAt:string|null; cancellationReason:string|null;
  appliedAt:string|null; appliedBy:number|null; endedAt:string|null; endedBy:number|null; endReason:string|null;
}
export interface Detail {
  entry:Entry; reason:string|null; requesterId:number|null; businessDate:string; lastWorkingDate:string|null;
  history:History; periods:Period[];
}
interface Page {items:Entry[]; page:number; size:number}
interface Directory extends Page {
  counts:Record<"total"|"pending"|"upcoming"|"active"|"returned"|"blocked",number>; businessDate:string;
}
interface Inbox extends Page {total:number}
interface Candidates {items:Person[]; businessDate:string}
interface Draft {employeeId:number; startDate:string; endDate:string; reason:string; version?:number}
interface Outcome {id:number; version:number; status:State}
export interface Actions {version:number; actions:Action[]; problem:string|null; evidenceComplete:boolean; taskId:number|null; taskVersion:number|null}
const base="/api/temporary-inactive-requests";
export const inactive = {
  list:(params:string)=>request<Directory>(base+"?"+params),
  inbox:(params:string)=>request<Inbox>(base+"/my-tasks?"+params),
  candidates:(search:string)=>request<Candidates>(base+"/candidates?search="+encodeURIComponent(search)),
  detail:(id:string)=>request<Detail>(base+"/"+id),
  actions:(key:string)=>request<Actions>(base+"/"+key),
  save:(draft:Draft,id?:number)=>request<Outcome>(base+(id?"/"+id:""),{
    method:id?"PATCH":"POST",body:JSON.stringify(draft),
  }),
  command:(id:number,action:Action,reason:string,permissions:Actions)=>{
    const {taskId,taskVersion,version}=permissions;
    const step=["approve","reject","reroute"].includes(action)?{taskId,taskVersion}:{};
    return request<Outcome>(base+"/"+id+"/"+action,{
      method:"POST",body:JSON.stringify({version,reason,confirmed:true,...step}),
    });
  },
};
