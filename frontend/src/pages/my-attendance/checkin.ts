import { API_BASE_URL, ApiRequestError } from "../../api/client.ts";
import type { CheckinEvent, Readiness } from "./types.ts";

export const checkinEvents: CheckinEvent[] = ["CHECK_IN", "CHECK_OUT"];
type PendingKeys = Partial<Record<CheckinEvent, string>>;
export type PendingCheckin = { workDate: string; deviceId: number; keys: PendingKeys };
const pendingStorageKey = (accountId: number, employeeId: number) =>
  `peoplebase.attendance.checkin:${API_BASE_URL}:${accountId}:${employeeId}`;

export function readPendingCheckin(accountId: number, employeeId: number): PendingCheckin | null {
  try {
    const value = JSON.parse(sessionStorage.getItem(pendingStorageKey(accountId, employeeId)) ?? "null");
    if (!value || typeof value.workDate !== "string" || !Number.isSafeInteger(value.deviceId) ||
        !value.keys || typeof value.keys !== "object") return null;
    return { workDate: value.workDate, deviceId: value.deviceId, keys: Object.fromEntries(
      checkinEvents.map(event => [event, value.keys[event]])
        .filter(([, key]) => typeof key === "string" && /^[\da-f]{8}(?:-[\da-f]{4}){3}-[\da-f]{12}$/i.test(key)),
    ) };
  } catch {
    return null;
  }
}

export function storePendingCheckin(accountId: number, employeeId: number, attempt: PendingCheckin) {
  try {
    const key = pendingStorageKey(accountId, employeeId);
    if (Object.keys(attempt.keys).length) sessionStorage.setItem(key, JSON.stringify(attempt));
    else sessionStorage.removeItem(key);
  } catch {
    // In-page retries still use the same key when browser storage is unavailable.
  }
}

export function pendingCheckinKeys(attempt: PendingCheckin | null, workDate: string, deviceId?: number): PendingKeys {
  return attempt && attempt.workDate === workDate && attempt.deviceId === deviceId ? attempt.keys : {};
}

export function networkStatus(readiness?: Readiness) {
  if (!readiness) return "Chưa xác minh";
  if (readiness.blockers.includes("NETWORK_AMBIGUOUS")) return "Cấu hình mạng chồng lấn";
  if (readiness.blockers.includes("NETWORK_NOT_ALLOWED")) return "Ngoài mạng được phép";
  return "Được phép";
}

export function unconfirmedCheckin(error: unknown) {
  if (!(error instanceof ApiRequestError)) return true;
  return error.status === 0 || error.status === 408 || error.status >= 500 ||
    (error.status >= 200 && error.status < 300);
}
