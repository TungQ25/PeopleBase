import { useState, useEffect, useMemo } from "react";
import { request, errorMessage } from "../../api/client";
import { Alert, LoadingState } from "../../components/Common";
import type { Schedule } from "./Schedules";
export function date(value?: string | null) {
  return value ? value.split("-").reverse().join("/") : "Không giới hạn";
}
export const root = "/api/attendance/";
export function useList<T>(path: string | null, revision = 0) {
  const [attempt, retry] = useState(0);
  const key = useMemo(
    () => ({ path, attempt, revision }),
    [path, attempt, revision],
  );
  const [result, set] = useState<{
    key: typeof key;
    data?: T;
    error?: string;
  }>();
  useEffect(() => {
    if (!path) return;
    const controller = new AbortController();
    request<T>(path, { signal: controller.signal })
      .then((data) => {
        if (!controller.signal.aborted) set({ key, data });
      })
      .catch((e) => {
        if (!controller.signal.aborted) set({ key, error: errorMessage(e) });
      });
    return () => controller.abort();
  }, [path, key]);
  const current = result?.key === key ? result : undefined;
  return {
    data: current?.data,
    state: !path ? null : current?.error ? (
      <Alert>
        {current.error}{" "}
        <button className="text-button" onClick={() => retry((n) => n + 1)}>
          Thử lại
        </button>
      </Alert>
    ) : !current ? (
      <LoadingState label="Đang tải dữ liệu…" />
    ) : null,
  };
}
export function post<T>(path: string, body: unknown) {
  return request<T>(root + path, {
    method: "POST",
    body: JSON.stringify(body),
  });
}
export const scheduleName = (s: Schedule) =>
  s.name + " · " + s.code + " · v" + s.revisionNo;
export const slots = { MORNING_SHIFT: "Sáng", AFTERNOON_SHIFT: "Chiều" };
export type Slot = keyof typeof slots;
