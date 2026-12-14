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
  if (status === 400) return "The submitted data is not valid.";
  if (status === 401) return "Your session is invalid or has expired.";
  if (status === 403)
    return "You do not have permission to perform this action.";
  if (status === 404) return "The requested resource was not found.";
  if (status === 409) return "This data conflicts with an existing record.";
  if (status === 429) return "Too many requests. Try again later.";
  if (status === 503) return "The service is temporarily unavailable. Try again later.";
  return "The server could not complete the request.";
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
      message: `Cannot connect to the PeopleBase API at ${API_BASE_URL}.`,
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
  if (error instanceof ApiRequestError && error.status === 429 && error.retryAfterSeconds !== undefined)
    return `${error.message} Retry after ${error.retryAfterSeconds} seconds.`;
  return error instanceof Error
    ? error.message
    : "An unexpected error occurred.";
}
