import { request } from "./client";

export interface Cycle {
  id: number; code: string; start_date: string; end_date: string; cycle_year: number; cycle_month: number;
  status: string; business_timezone: string; assignment_deadline: string | null; progress_cutoff: string | null;
  review_deadline: string | null; scoring_policy_id: number; rating_policy_id: number;
  version?: string; canManage?: boolean; finalizationBlockers?: string[];
}
export interface Definition {
  id: number; code: string; name: string; description: string | null; revision_no: number; status: string;
  measurement_unit: string; scoring_method: string; aggregation_method: string; system_source: string;
  default_weight_pct: string | null; revisions?: Definition[]; canManage?: boolean;
  bindingStatus?: string; systemMetricBinding?: {metric_code:string;source_kind:string;measurement_unit:string;grain:string;aggregation:string;observation_rule:string}|null;
}
export interface Policy { id: number; code: string; revision_no: number; score_cap_pct?: number }
export interface Policies { scoring: Policy[]; rating: Policy[]; bands: {policy_id: number; rating: string; score_span: string; coefficient: number}[]; canManage: boolean; rounding: string }
export interface Page<T> { items: T[]; total: number; page: number; size: number }
export interface History { id: number; action: string; actor_username: string; occurred_at: string; reason: string; before_data: string | null; after_data: string }

export function kpiApi(token: string, signal?: AbortSignal) {
  const options = { accessToken: token, signal, cache: "no-store" as const };
  return {
    cycles: (query = "") => request<Page<Cycle>>("/api/kpi-cycles?" + query, options),
    cycle: (id: number) => request<Cycle>(`/api/kpi-cycles/${id}`, options),
    definitions: (query = "") => request<Page<Definition>>("/api/kpi-definitions?" + query, options),
    definition: (id: number) => request<Definition>(`/api/kpi-definitions/${id}`, options),
    policies: () => request<Policies>("/api/kpi-policies", options),
    history: (type: string, id: number) => request<History[]>(`/api/kpi-foundation/history/${type}/${id}`, options),
    write: (path: string, body: unknown, method = "POST") => request<void>("/api/" + path, { ...options, method, body: JSON.stringify(body) }),
  };
}
