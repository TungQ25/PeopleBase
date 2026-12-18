import type { Page } from "./attendanceDayData";
import type { Period } from "./periodRules";

export const periodRoot = "/api/attendance/periods";
export type CycleOption = {id:number;code:string;revisionNo:number};
export type PeriodItem = {period:Period;cycle:CycleOption;openPeriodIssues:number;canReview:boolean;canReconcile:boolean;canFinalize:boolean;
  canReopen:boolean;reopenBlocker:string|null};
export type PeriodWorkspace = {businessDate:string;timezone:string;cycles:CycleOption[];periods:Page<PeriodItem>};
export type BlockedDay = {workDate:string;issueIds:number[];reasons:string[]};
export type Readiness = {
  periodId:number;version:number;state:string;ready:boolean;employeeCount:number;observedAt:string;reasons:string[];
  blockedEmployees:{employeeId:number;days:BlockedDay[]}[];blockingIssuesByCode:Record<string,number>;
};
export type Queued = {periodId:number;periodVersion:number;employeeCount:number;taskCount:number};
export type ReconciliationPreview = {
  periodId:number;version:number;from:string;to:string;employeeCount:number;employeeDayCount:number;schedules:{id:number;name:string}[];
};
export type ReconciliationProgress = {
  requestKey:string;queuedAt:string;from:string;to:string;employeeCount:number;taskCount:number;
  ready:number;running:number;waiting:number;done:number;
};

export function currentReadiness(period:Period,check:Readiness|undefined) {
  return check && check.periodId === period.id && check.version === period.version && check.state === period.state ? check : undefined;
}
