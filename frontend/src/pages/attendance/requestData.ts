import { label } from "../my-attendance/format";

export const missingRoot = "/api/attendance/missing-requests";
export type RequestPerson = {id:number;name:string;code:string};
export type RequestRow = {
  id:number; reference:string; employee:RequestPerson; department:{id:number;name:string}|null;
  workDate:string; slot:string|null; event:string|null; proposedAt:string|null; submittedAt:string|null;
  status:string; intakeSource:string|null; logId:number|null; oldDeviceId:number|null; newDeviceId:number|null;
};

export function requestStatus(status: string,logId?: number | null) {
  if (logId || status === "COMPLETED") return "Đã áp dụng";
  if (status === "PENDING") return "Chờ duyệt";
  return label(status);
}
