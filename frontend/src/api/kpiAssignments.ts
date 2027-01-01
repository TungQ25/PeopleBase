import { request } from "./client";
import type { Cycle, Definition, History, Page } from "./kpiFoundation";
export interface AssignmentRevision { revision_no:number; definition_id:number; target_value:string|null; weight_pct:string; effective_date:string; employee_assignment_id:number|null; department_id:number|null; team_id:number|null; reviewer_id:number|null; actor_id:number; reason:string; measurement_unit:string; scoring_method:string }
export interface Progress { id:number; assignment_revision_no:number; reported_actual:string; observed_at:string; recorded_at:string; actor_id:number; note:string|null }
export interface Assignment { id:number; employee_id:number; cycle_id:number; kpi_code:string; status:string; current_revision_no:number|null; employeeCode:string; employeeName:string; version:string; revision:AssignmentRevision|null; revisions:AssignmentRevision[]; progress:Progress[]; canAssign:boolean; canReport:boolean; canCancel:boolean; cancellationBlockers:string[]; activeWeightTotal:string|null; evidenceStatus:"UNVERIFIED" }
export interface Choices { cycles:Cycle[]; definitions:Definition[]; canAssign:boolean; businessDate:string }
export function assignmentApi(token:string,signal?:AbortSignal){
  const options={accessToken:token,signal,cache:"no-store" as const};
  return {
    employees:(search="",page=0)=>request<{employees:{id:number;code:string;name:string}[];hasNext:boolean}>("/api/kpi-assignments/choices?"+new URLSearchParams({search,page:String(page)}),options),
    choices:(id:number)=>request<Choices>(`/api/kpi-assignments/choices?employeeId=${id}`,options),
    list:(employee:number,cycle:number,page:number)=>request<Page<Assignment>>(`/api/kpi-assignments?employeeId=${employee}&cycleId=${cycle}&page=${page}`,options),
    detail:(id:number)=>request<Assignment>(`/api/kpi-assignments/${id}`,options),
    history:(id:number)=>request<History[]>(`/api/kpi-assignments/${id}/history`,options),
    write:(suffix:string,body:unknown)=>request<void>("/api/kpi-assignments"+suffix,{...options,method:"POST",body:JSON.stringify(body)}),
  };
}
