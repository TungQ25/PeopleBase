import {request} from "./client";
import type {Page} from "./kpiFoundation";
export interface BonusPolicy {id:number;code:string;revision_no:number;rating_policy_id:number;base_bonus_amount:string;currency:string;allow_draft_cancellation:boolean;effective_from:string;effective_to:string|null;status?:string;published_policy_id?:number;predecessor_policy_id?:number|null;version:string;canManage?:boolean;reason?:string;tiers?:Tier[];history?:{action:string;actor_username:string;occurred_at:string;reason:string}[]}
export interface Tier {rating:string;score_span:string;coefficient:string}
export interface BonusReview {id:number;employee_id:number;employee_name:string;employee_code:string;cycle_id:number;version_no:number;rating:string;final_kpi_score:string;cycle_end:string;canPrepare:boolean}
export interface Proposal {id:number;award_id:number;employee_id:number;employee_name:string;employee_code:string;cycle_id:number;review_version_id:number;version_no:number;rating:string;final_kpi_score:string;calculated_amount:string;proposed_amount:string;approved_amount:string|null;adjustment_reason:string|null;payout_period_code:string;status:string;version:string;actions:string[];policy:BonusPolicy;tier:Tier;history:Proposal[];decisions:{action:string;actor_id:number;decided_at:string;reason:string}[]}
export interface Quote {ready:boolean;blockers:string[];sourceVersion:string|null;reviewVersionId:number;calculatedAmount:string|null;currency:string|null;bonusPolicyId:number|null;tierId:number|null;policyRevision:number|null;payoutPeriodCode:string}
export interface PayoutPeriod {id:number;code:string;start:string;end:string;payoutTarget:string;status:string}
export interface BonusCapabilities {canViewPolicies:boolean;canManagePolicies:boolean;reviewProofAvailable:boolean;payoutProofAvailable:boolean}
export const bonusApi=(token:string,signal?:AbortSignal)=>{const options={accessToken:token,signal,cache:"no-store" as const};const get=<T>(path:string)=>request<T>("/api/kpi-bonus"+path,options);return {
  capabilities:()=>get<BonusCapabilities>("/capabilities"),cycles:()=>get<{id:number;code:string}[]>("/cycles"),
  proposals:(cycle:string,status:string,page:number)=>get<Page<Proposal>>("/proposals?"+new URLSearchParams({...(cycle?{cycleId:cycle}:{}),status,page:String(page)})),
  proposal:(id:number)=>get<Proposal>(`/proposals/${id}`),reviews:(cycle:string,page:number)=>get<Page<BonusReview>>(`/reviews?cycleId=${cycle}&page=${page}`),
  periods:(id:number)=>get<PayoutPeriod[]>(`/reviews/${id}/periods`),
  preview:(review:number,period:string)=>request<Quote>("/api/kpi-bonus/previews",{...options,method:"POST",body:JSON.stringify({reviewVersionId:review,payoutPeriodCode:period})}),
  policies:(draft:boolean,page:number)=>get<Page<BonusPolicy>>(`/${draft?"policy-drafts":"policies"}?page=${page}`),
  policy:(id:number,draft:boolean)=>get<BonusPolicy>(`/${draft?"policy-drafts":"policies"}/${id}`),
  ratings:()=>get<(Tier&{id:number;code:string;revision_no:number})[]>("/rating-policies"),
  write:(path:string,body:unknown,method="POST")=>request<void>("/api/kpi-bonus"+path,{...options,method,body:JSON.stringify(body)}),
};};
