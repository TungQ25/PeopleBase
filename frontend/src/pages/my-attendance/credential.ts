import { API_BASE_URL } from "../../api/client.ts";
export interface DeviceCredential { deviceId: number; key: string }
export interface CandidateCredential extends DeviceCredential { label: string }
const storageKey = (accountId: number, employeeId: number) => `peoplebase.attendance.device:${API_BASE_URL}:${accountId}:${employeeId}`;
export function readCredential(accountId: number, employeeId: number, activeDeviceId?: number | null): DeviceCredential | null {
  const candidate = readCandidate(accountId,employeeId);
  if (activeDeviceId && candidate?.deviceId === activeDeviceId) return candidate;
  try {
    const c = JSON.parse(localStorage.getItem(storageKey(accountId, employeeId)) ?? "null");
    return c && Number.isSafeInteger(c.deviceId) && c.deviceId > 0 &&
      (activeDeviceId === undefined || c.deviceId === activeDeviceId) &&
      /^[A-Za-z0-9_-]{43}$/.test(c.key) ? c : null;
  } catch { return null; }
}
export function readCandidate(accountId:number,employeeId:number):CandidateCredential|null {
  try { const c=JSON.parse(localStorage.getItem(storageKey(accountId,employeeId)+":candidate")??"null");
    return c && Number.isSafeInteger(c.deviceId) && c.deviceId>0 && /^[A-Za-z0-9_-]{43}$/.test(c.key) && typeof c.label==="string" ? c : null;
  } catch {return null;}
}
export function saveCandidate(accountId:number,employeeId:number,candidate:CandidateCredential) {
  localStorage.setItem(storageKey(accountId,employeeId)+":candidate",JSON.stringify(candidate));
}
export interface Registration {requestKey:string;label:string;deviceKey:string}
export function readRegistration(accountId:number,employeeId:number):Registration|null {
  try {const r=JSON.parse(localStorage.getItem(storageKey(accountId,employeeId)+":registration")??"null");
    return r && typeof r.requestKey==="string" && typeof r.label==="string" && /^[A-Za-z0-9_-]{43}$/.test(r.deviceKey) ? r : null;
  } catch {return null;}
}
export function saveRegistration(accountId:number,employeeId:number,r:Registration) {
  localStorage.setItem(storageKey(accountId,employeeId)+":registration",JSON.stringify(r));
}
export function clearRegistration(accountId:number,employeeId:number) { localStorage.removeItem(storageKey(accountId,employeeId)+":registration"); }
export function saveCredential(accountId: number, employeeId: number, value: DeviceCredential) {
  localStorage.setItem(storageKey(accountId, employeeId), JSON.stringify(value));
}
export function createDeviceKey() {
  return btoa(String.fromCharCode(...crypto.getRandomValues(new Uint8Array(32)))).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
}
