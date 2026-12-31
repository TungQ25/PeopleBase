import {isTaskId} from "../lifecycle-tasks/model.ts";
export type KpiTaskKind="MANAGER_REVIEW"|"HR_APPROVAL"|"BONUS_APPROVAL";
export type KpiTask={kind:KpiTaskKind;category:"ASSIGNED"|"ELIGIBLE";sourceId:string;sourceVersion:string;cycleId:string;cycleCode:string;employeeId:string;employeeCode:string;employeeName:string;status:string};
export type KpiTaskPage={pendingCount:number;assignedCount:number;eligibleCount:number;total:number;page:number;size:number;items:KpiTask[]};
export const kpiTaskTitles:Record<KpiTaskKind,string>={MANAGER_REVIEW:"Đánh giá KPI được giao",HR_APPROVAL:"Phê duyệt đánh giá KPI",BONUS_APPROVAL:"Phê duyệt thưởng KPI"};
export const kpiTaskCategory={ASSIGNED:"Được giao cho tôi",ELIGIBLE:"Đủ điều kiện phê duyệt"};
export function kpiTaskDestination(task:KpiTask){
  if(![task.sourceId,task.employeeId,task.cycleId].every(isTaskId))return undefined;
  const q=new URLSearchParams({employeeId:task.employeeId,cycleId:task.cycleId});
  q.set(task.kind==="BONUS_APPROVAL"?"proposalId":"reviewVersionId",task.sourceId);
  return (task.kind==="BONUS_APPROVAL"?"/kpi-bonus?":"/kpi-reviews?")+q;
}
// Existing native command UIs use numeric DTO IDs. Never round an inbox int64 into another source.
export function kpiSourceSelection(q:URLSearchParams,field:"reviewVersionId"|"proposalId"){
  if(!q.has(field))return undefined;
  const ids=[q.get(field),q.get("employeeId"),q.get("cycleId")];
  if(!ids.every(id=>isTaskId(id)&&Number.isSafeInteger(Number(id))))return null;
  return {id:Number(ids[0]),employee:Number(ids[1]),cycle:Number(ids[2])};
}
