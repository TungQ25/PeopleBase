import type { EmployeeStatus } from "../types";
import { request } from "./client";

export type State = "DRAFT" | "PENDING" | "APPROVED" | "COMPLETED" | "CANCELLED" | "REJECTED";
export type Phase = "NONE" | "UPCOMING" | "DUE" | "OVERDUE" | "RECONCILING" | "COMPLETED" | "INCONSISTENT";
interface Person {
  employeeId:number; employeeCode:string; fullName:string; employeeStatus:EmployeeStatus;
  department:string|null; team:string|null; position:string|null;
}
export interface Entry {
  id:number; code:string; employee:Person; status:State; phase:Phase; blocked:boolean; version:number;
  proposedLwd:string; approvedLwd:string|null; effectiveDate:string|null;
}
interface History {
  approvals:{number:number; code:string; status:string; actorId:number|null; decision:string|null; decidedAt:string|null; reason:string|null}[];
  issues:{code:string; blocking:boolean; createdAt:string; resolvedAt:string|null}[];
  createdAt:string; submittedAt:string|null; decidedAt:string|null; cancelledAt:string|null; cancellationReason:string|null;
}
export interface Detail {
  entry:Entry; reason:string|null; requesterId:number|null; businessDate:string; history:History;
  completion:{appliedAt:string|null; reconciledAt:string|null; accountStatus:string|null};
}
interface Directory {
  counts:Record<"total"|"pending"|"scheduled"|"reconciling"|"completed"|"blocked",number>;
  items:Entry[]; page:number; size:number; current:Entry|null; businessDate:string;
}
export type Action = "edit"|"submit"|"cancel"|"approve"|"reject"|"reroute"|"apply"|"retry"|"record-issue"|"reconcile"|"exceptions";
export interface Actions {
  version:number; taskId:number|null; taskVersion:number|null; actions:Action[]; problem:string|null;
  evidenceComplete:boolean; endsHrHead:boolean;
}
interface Candidates {items:Person[]; businessDate:string}
interface Sources {contractResolved:boolean;leaveRequests:number;overtimeRequests:number}
interface Draft {employeeId:number;proposedLwd:string;reason:string;version?:number}
interface Outcome {id:number;version:number;status:State}
const base="/api/resignation-requests";
export const resignations = {
  list:(query:string)=>request<Directory>(base+query),
  candidates:(q:string)=>request<Candidates>(base+"/candidates?search="+encodeURIComponent(q)),
  actions:(path:string)=>request<Actions>(base+path),
  sources:(id:string)=>request<Sources>(base+"/"+id+"/exceptions"),
  inbox:(query:string)=>request<{items:Entry[];total:number}>(base+"/my-tasks?"+query),
  save:(draft:Draft,id?:number)=>request<Outcome>(base+(id?"/"+id:""),{
    method:id?"PATCH":"POST",body:JSON.stringify(draft),
  }),
  command:(id:number,action:Action,reason:string,confirmHrManagerEnd:boolean,a:Actions)=>{
    const step=["approve","reject","reroute"].includes(action)?{taskId:a.taskId,taskVersion:a.taskVersion}:{};
    return request<Outcome>(base+"/"+id+"/"+action,{
      method:"POST",body:JSON.stringify({version:a.version,reason,confirmed:true,confirmHrManagerEnd,...step}),
    });
  },
  detail:(path:string)=>request<Detail>(base+path),
};
