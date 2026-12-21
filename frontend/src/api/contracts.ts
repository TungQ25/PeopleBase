import { request } from "./client.ts";

export interface Contract {
  id: number;
  code: string;
  type: "PROBATION" | "FIXED_TERM" | "INDEFINITE_TERM";
  status: "DRAFT" | "PENDING_EFFECTIVE" | "ACTIVE" | "EXPIRED" | "TERMINATED" | "CANCELLED";
  startDate: string;
  endDate: string | null;
  signedDate: string | null;
  terminationDate: string | null;
  expiringSoon: boolean;
  employeeId: number | null;
  employeeCode: string | null;
  employeeName: string | null;
  department: string | null;
}

export interface ContractPage {
  items: Contract[];
  total: number;
  page: number;
  size: number;
  today: string;
  summary: { total: number; active: number; pending: number; expiringSoon: number; drafts: number };
  departments: { id: number; name: string }[];
}

export function contractList(query: string, signal: AbortSignal) {
  return request<ContractPage>("/api/contracts?" + query, { signal, cache: "no-store" });
}

export function contractDetail(id: string, signal: AbortSignal) {
  return request<Contract>("/api/contracts/" + id, { signal, cache: "no-store" });
}

export function employeeContracts(query: string, signal: AbortSignal) {
  const [id, page] = query.split("/");
  return request<ContractPage>(`/api/employees/${id}/contracts?page=${page}`, { signal, cache: "no-store" });
}
