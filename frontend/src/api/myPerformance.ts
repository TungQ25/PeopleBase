import {request} from "./client";
import type {Page} from "./kpiFoundation";
export interface MyKPICycle {id:number;code:string;start_date:string;end_date:string;status:string;progress_cutoff:string|null;business_timezone:string}
export interface MyKPI {id:number;cycleId:number;code:string;status:string;version:string;canReport:boolean;evidenceStatus:"UNVERIFIED";revision:{revision_no:number;definition_id:number;name:string;reviewer:string;measurement_unit:string;scoring_method:string;aggregation_method:string;target_value:string|null;weight_pct:string;effective_date:string};progress:{id:number;assignment_revision_no:number;reported_actual:string;observed_at:string;recorded_at:string;note:string|null;actor:string}[]}
export interface MyKPIPage extends Page<MyKPI> {activeCount:number;activeWeightTotal:string|null}
export interface MyKPIReview {cycleId:number;cycleCode:string;cycleStart:string;cycleEnd:string;version:number;status:"LOCKED"|"SUPERSEDED";finalScore:string|null;rating:string|null}
export function myPerformanceApi(token:string,signal?:AbortSignal){const options={accessToken:token,signal,cache:"no-store" as const};return {
  cycles:()=>request<{items:MyKPICycle[];businessDate:string}>("/api/my-performance/cycles",options),
  reviews:()=>request<{items:MyKPIReview[]}>("/api/my-performance/reviews",options),
  assignments:(query:string)=>request<MyKPIPage>("/api/my-performance/assignments?"+query,options),
  detail:(id:number)=>request<MyKPI>(`/api/my-performance/assignments/${id}`,options),
  report:(id:number,body:unknown)=>request<void>(`/api/my-performance/assignments/${id}/progress`,{...options,method:"POST",body:JSON.stringify(body)}),
};}
