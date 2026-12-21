import { useEffect, useMemo, useState } from "react";
import { Alert, LoadingState } from "../../components/Common";
import { request, ApiRequestError } from "../../api/client";
export const root = "/api/me/attendance/";
export function message(error: unknown) {
  if (error instanceof ApiRequestError && error.status === 0) return "Không kết nối được máy chủ. Kiểm tra kết nối và thử lại.";
  if (error instanceof ApiRequestError && error.status === 401) return "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.";
  return error instanceof Error ? error.message : "Không thực hiện được thao tác. Vui lòng thử lại.";
}
export function useData<T>(path: string | null, revision = 0, headers?: Record<string, string>) {
  const [attempt, retry] = useState(0);
  const headerKey = JSON.stringify(headers ?? {});
  const key = useMemo(() => ({ path, revision, attempt, headerKey }), [path, revision, attempt, headerKey]);
  const [result, set] = useState<{ key: typeof key; data?: T; error?: string; errorStatus?: number }>();
  useEffect(() => {
    if (!path) return;
    const controller = new AbortController();
    request<T>(path, { signal: controller.signal, headers: JSON.parse(key.headerKey) })
      .then(data => { if (!controller.signal.aborted) set({ key, data }); })
      .catch(error => { if (!controller.signal.aborted) set({
        key, error: message(error), errorStatus: error instanceof ApiRequestError ? error.status : undefined,
      }); });
    return () => controller.abort();
  }, [path, key]);
  const current = result?.key === key ? result : undefined;
  return { data: current?.data, failed: Boolean(current?.error), errorStatus: current?.errorStatus, state: !path ? null : current?.error ? <Alert>{current.error} <button className="text-button" onClick={() => retry(n => n + 1)}>Thử lại</button></Alert>
    : !current ? <LoadingState label="Đang tải dữ liệu…" /> : null };
}
export const post = <T,>(path: string, body: unknown, headers?: Record<string, string>) => request<T>(path, { method: "POST", body: JSON.stringify(body), headers });
