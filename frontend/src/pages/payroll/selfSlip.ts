import type { Version } from "./Slip";
export function visible(v: Version, employee: number, id: number) {
  return (
    v.employeeId === employee &&
    v.payslipId === id &&
    v.complete &&
    v.selected &&
    v.runStatus === "APPROVED"
  );
}
export function readId(value: string) {
  const n = Number(value);
  return /^[1-9]\d*$/.test(value) && Number.isSafeInteger(n) ? n : null;
}
