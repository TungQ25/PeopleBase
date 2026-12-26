import { request } from "./client.ts";

type FinalizedStatus = "PENDING_EFFECTIVE" | "ACTIVE" | "EXPIRED";

export interface Contract {
  id: number;
  draftVersion?: number;
  actions?: { returnVersion: number | null; cancelVersion: number | null; codeLocked: boolean };
  termination?: { version: number; businessDate: string; approvedLastDay: boolean; gapDays: number };
  activation?: { version: number | null; businessDate: string; effectiveFrom: string; overdueDays: number; blocker: string | null };
  expiration?: { version: number | null; businessDate: string; effectiveFrom: string | null; overdueDays: number; blocker: string | null };
  finalization?: {
    version: number | null;
    expectedStatus: FinalizedStatus | null;
    businessDate: string;
    blocker: string | null;
  };
  renewal?: { sourceCode: string; effectiveEnd: string; suggestedStart: string; sourceVersion?: number };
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
  canCreate: boolean;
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

export interface ContractEvent {
  id: string;
  action: string;
  actor: string | null;
  occurredAt: string;
  before: Pick<Contract, "code" | "type" | "status" | "signedDate" | "startDate" | "endDate" | "terminationDate"> | null;
  after: ContractEvent["before"];
  reason: string | null;
  warnings: string[];
}
export interface ContractEvents { items: ContractEvent[]; nextCursor: string | null; warnings: string[] }
export function contractHistory(key: string, signal: AbortSignal) {
  const [id, cursor] = key.split("/");
  const query = new URLSearchParams({ size: "20" });
  if (cursor) query.set("before", cursor);
  return request<ContractEvents>(`/api/contracts/${id}/history?${query}`, { signal, cache: "no-store" });
}

export function finalizeContract(id: number, version: number) {
  return request<{ id: number; version: number; status: FinalizedStatus }>(
    "/api/contracts/" + id + "/finalize", { method: "POST", body: JSON.stringify({ version }) });
}

export function terminateContract(id: number, version: number, terminationDate: string, reason: string) {
  return request<{ id: number; version: number }>("/api/contracts/" + id + "/terminate", {
    method: "POST", body: JSON.stringify({ version, terminationDate, reason: reason.trim(), confirmed: true }),
  });
}

export function activateContract(id: number, version: number, reason: string) {
  return request<{ id: number; version: number; status: "ACTIVE" }>("/api/contracts/" + id + "/activate", {
    method: "POST", body: JSON.stringify({ version, reason: reason.trim(), confirmed: true }),
  });
}

export function expireContract(id: number, version: number, reason: string) {
  return request<{ id: number; version: number; status: "EXPIRED" }>("/api/contracts/" + id + "/expire", {
    method: "POST", body: JSON.stringify({ version, reason: reason.trim(), confirmed: true }),
  });
}

export function decideContract(id: number, command: "cancel" | "return-to-draft", version: number, reason: string) {
  return request<{ id: number; version: number }>("/api/contracts/" + id + "/" + command, {
    method: "POST", body: JSON.stringify({ version, reason: reason.trim(), confirmed: true }),
  });
}

export function employeeContracts(query: string, signal: AbortSignal) {
  const [id, page] = query.split("/");
  return request<ContractPage>(`/api/employees/${id}/contracts?page=${page}`, { signal, cache: "no-store" });
}

interface DraftPeople {
  items: { id: number; code: string; name: string }[];
  total: number;
  page: number;
  size: number;
}

export function draftEmployees(query: string, signal: AbortSignal) {
  return request<DraftPeople>("/api/contracts/draft-employees?" + query, { signal, cache: "no-store" });
}

type DraftTerms = Pick<Contract, "code" | "type" | "startDate" | "endDate" | "signedDate">;
type DraftTarget = { employeeId: number } | { id: number; version: number } | { id: number; sourceVersion: number };

export function saveDraft({ code, type, startDate, endDate, signedDate }: DraftTerms, target: DraftTarget) {
  const path = "id" in target ? "/api/contracts/" + target.id : "/api/contracts";
  const key = "sourceVersion" in target ? { sourceVersion: target.sourceVersion }
    : "version" in target ? { version: target.version } : { employeeId: target.employeeId };
  return request<{ id: number; version: number }>("sourceVersion" in target ? path + "/renewals" : path, {
    method: "version" in target ? "PATCH" : "POST",
    body: JSON.stringify({ ...key, code: code.trim(), type, startDate, endDate, signedDate }),
  });
}

export const personalStatuses = ["ACTIVE", "PENDING_EFFECTIVE", "EXPIRED", "TERMINATED"] as const;
export type MyContract = Pick<Contract, "code" | "type" | "startDate" | "endDate" | "signedDate" |
  "terminationDate" | "expiringSoon"> & { status: typeof personalStatuses[number] };
export interface MyContractPage {
  items: MyContract[];
  total: number;
  page: number;
  size: number;
  summary: Pick<ContractPage["summary"], "total" | "active" | "pending" | "expiringSoon">;
  current: MyContract | null;
}

export function myContracts(query: string, signal: AbortSignal) {
  return request<MyContractPage>("/api/contracts/me" + (query ? "?" + query : ""), { signal, cache: "no-store" });
}

// The personal projection contains the official code only. Keep slashes out of the path segment.
export function personalContractKey(code: string) {
  return "~" + btoa(String.fromCharCode(...new TextEncoder().encode(code)))
    .replaceAll("+", "-").replaceAll("/", "_").replace(/=+$/, "");
}

export async function myContractDetail(id: string, signal: AbortSignal) {
  if (!/^(?:[1-9]\d{0,18}|~[A-Za-z0-9_-]{1,267})$/.test(id)) throw new Error("Liên kết hợp đồng không hợp lệ.");
  return request<MyContract>("/api/contracts/me/" + id, { signal, cache: "no-store" });
}
