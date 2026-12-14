import { API_BASE_URL } from "../../api/client.ts";
export interface DeviceCredential { deviceId: number; key: string }
const storageKey = (accountId: number, employeeId: number) => `peoplebase.attendance.device:${API_BASE_URL}:${accountId}:${employeeId}`;
export function readCredential(accountId: number, employeeId: number): DeviceCredential | null {
  try {
    const c = JSON.parse(localStorage.getItem(storageKey(accountId, employeeId)) ?? "null");
    return c && Number.isSafeInteger(c.deviceId) && c.deviceId > 0 && /^[A-Za-z0-9_-]{43}$/.test(c.key) ? c : null;
  } catch { return null; }
}
export function saveCredential(accountId: number, employeeId: number, value: DeviceCredential) {
  localStorage.setItem(storageKey(accountId, employeeId), JSON.stringify(value));
}
export function createDeviceKey() {
  return btoa(String.fromCharCode(...crypto.getRandomValues(new Uint8Array(32)))).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
}
