import { downloadPdf, request } from "./client.ts";

export interface ContractDocument {
  current: { revision: string; contentType: string; byteSize: number; uploadedAt: string } | null;
  ready: boolean;
  canUpload: boolean;
}

export function contractDocument(id: number, signal: AbortSignal) {
  return request<ContractDocument>(`/api/contracts/${id}/document?metadata=true`, { signal, cache: "no-store" });
}

export function downloadContractDocument(id: number, signal: AbortSignal) {
  return downloadPdf(`/api/contracts/${id}/document`, signal);
}

export function uploadContractDocument(id: number, file: File, revision?: string) {
  const body = new FormData();
  body.append("file", file);
  if (revision !== undefined) body.append("revision", revision);
  return request<void>(`/api/contracts/${id}/document`, { method: "PUT", body });
}
