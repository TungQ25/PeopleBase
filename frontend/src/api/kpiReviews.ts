import {request} from "./client";
import type {Page} from "./kpiFoundation";
export interface Review {id:number;review_id:number;version_no:number;employee_id:number;cycle_id:number;status:string;version:string;final_kpi_score:string|null;rating:string|null;reviewer_comment:string|null;achievement:string|null;improvement_area:string|null;action_plan:string|null;actions:string[];evidenceAvailable:boolean;canSelectCorrectionReviewer:boolean;blockedDependencies:string[];assignments:{assignment_id:number;revision_no:number;name:string;scoring_method:string;target_value:string|null;weight_pct:string}[];results:{id:number;assignment_id:number;assignment_revision_no:number;verified_actual:string|null;computed_score:string|null;reviewed_score:string|null;final_score:string}[];decisions:{action:string;actor_id:number;decided_at:string;reason:string|null}[];history:{id:number;version_no:number;status:string;final_kpi_score:string|null;rating:string|null}[];evidenceChoices?:{id:number;assignment_id:number;assignment_revision_no:number;source_kind:string;note:string|null}[]}
export const reviewApi=(token:string,signal?:AbortSignal)=>{const options={accessToken:token,signal,cache:"no-store" as const};return {
  list:(employee:number,cycle:number)=>request<Page<Review>&{canCreate:boolean}>(`/api/kpi-reviews?employeeId=${employee}&cycleId=${cycle}`,options),
  detail:(id:number)=>request<Review>(`/api/kpi-reviews/${id}`,options),
  reviewers:(id:number,search:string,page:number)=>request<{items:{id:number;name:string}[];hasNext:boolean}>(`/api/kpi-reviews/${id}/reviewers?`+new URLSearchParams({search,page:String(page)}),options),
  write:(path:string,body:unknown,method="POST")=>request<void>("/api/kpi-reviews"+path,{...options,method,body:JSON.stringify(body)}),
};};
