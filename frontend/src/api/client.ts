import { fieldMessages, translatedDetail } from "../locale/errors.ts";
import type { ApiErrorBody } from "../types";
import { readSession } from "./session.ts";

export const API_BASE_URL = (
  import.meta.env?.VITE_API_BASE_URL || "http://localhost:8080"
).replace(/\/$/, "");

let unauthorizedHandler: ((accessToken: string) => void) | undefined;

export function setUnauthorizedHandler(handler?: (accessToken: string) => void) {
  unauthorizedHandler = handler;
}

export class ApiRequestError extends Error {
  status: number;
  fieldErrors: Record<string, string>;

  get fieldMessages() { return fieldMessages(this.fieldErrors); }

  readonly retryAfterSeconds?: number;
  constructor(status: number, body?: ApiErrorBody, retryAfterSeconds?: number) {
    super(body?.message || defaultMessage(status));
    this.name = "ApiRequestError";
    this.status = status;
    this.fieldErrors = body?.fieldErrors ?? {};
    this.retryAfterSeconds = retryAfterSeconds;
  }
}

function defaultMessage(status: number) {
  if (status === 400) return "Dữ liệu gửi lên chưa hợp lệ.";
  if (status === 401) return "Phiên đăng nhập không hợp lệ hoặc đã hết hạn.";
  if (status === 403)
    return "Bạn không có quyền thực hiện thao tác này.";
  if (status === 404) return "Không tìm thấy dữ liệu yêu cầu.";
  if (status === 409) return "Dữ liệu xung đột với bản ghi hiện có.";
  if (status === 429) return "Bạn đã gửi quá nhiều yêu cầu.";
  if (status === 503) return "Dịch vụ tạm thời không khả dụng. Vui lòng thử lại sau.";
  return "Máy chủ không thể xử lý yêu cầu.";
}

export async function request<T>(path: string, options: RequestInit & { accessToken?: string | null } = {}): Promise<T> {
  return parseResponse<T>(await send(path, options));
}

export async function downloadHtml(path: string, signal: AbortSignal): Promise<Blob> {
  const response = await send(path, { signal, cache: "no-store" });
  if (response.headers.get("Content-Type")?.split(";")[0].trim() !== "text/html")
    throw new Error("Máy chủ không trả về tệp HTML hợp lệ.");
  return response.blob();
}

export async function downloadPdf(path: string, signal: AbortSignal): Promise<Blob> {
  const response = await send(path, { signal, cache: "no-store" });
  if (response.headers.get("Content-Type")?.split(";")[0].trim() !== "application/pdf")
    throw new Error("Máy chủ không trả về tệp PDF hợp lệ.");
  return response.blob();
}

export async function downloadWorkbook(path: string, signal: AbortSignal): Promise<Blob> {
  const response = await send(path, { signal, cache: "no-store" });
  if (response.headers.get("Content-Type")?.split(";")[0].trim() !== "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    throw new Error("Máy chủ không trả về tệp Excel hợp lệ.");
  return response.blob();
}

async function send(
  path: string,
  { accessToken = readSession()?.accessToken, ...options }: RequestInit & { accessToken?: string | null } = {},
): Promise<Response> {
  const headers = new Headers(options.headers);
  if (typeof options.body === "string" && !headers.has("Content-Type"))
    headers.set("Content-Type", "application/json");
  if (accessToken) headers.set("Authorization", `Bearer ${accessToken}`);

  let response: Response;
  try {
    response = await fetch(`${API_BASE_URL}${path}`, { ...options, headers });
  } catch (error) {
    if (options.signal?.aborted) throw error;
    throw new ApiRequestError(0, {
      message: `Không thể kết nối với API PeopleBase tại ${API_BASE_URL}.`,
    });
  }

  if (!response.ok) {
    let body: ApiErrorBody | undefined;
    try {
      body = (await response.json()) as ApiErrorBody;
    } catch {
      body = undefined;
    }
    if (response.status === 401 && accessToken) unauthorizedHandler?.(accessToken);
    const retryAfter = response.headers.get("Retry-After");
    const seconds = retryAfter && /^\d+$/.test(retryAfter) ? Number(retryAfter) : undefined;
    throw new ApiRequestError(response.status, body, seconds !== undefined && Number.isSafeInteger(seconds) && seconds > 0 ? seconds : undefined);
  }

  return response;
}

async function parseResponse<T>(response: Response): Promise<T> {
  if (response.status === 204 || response.status === 205) return undefined as T;
  const text = await response.text();
  if (!text && response.status === 202) return undefined as T;
  try {
    return JSON.parse(text) as T;
  } catch {
    throw new ApiRequestError(response.status, { message: "Phản hồi từ máy chủ không đúng định dạng." });
  }
}

export function errorMessage(error: unknown) {
  if (error instanceof ApiRequestError && error.status === 429) {
    const retry = error.retryAfterSeconds === undefined
      ? "Vui lòng thử lại sau."
      : `Thử lại sau ${error.retryAfterSeconds} giây.`;
    return `${translatedDetail(error.message)} ${retry}`;
  }
  return error instanceof Error
    ? translatedDetail(error.message)
    : "Đã xảy ra lỗi ngoài dự kiến.";
}
