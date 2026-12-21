import { dayLabels, timeSeconds } from "./model.ts";

export type PolicyWindow = {
  scheduleId: number;
  dayContext: string;
  compensationType: string;
  startTime: string;
  endTime: string;
  paidMultiplier: string | null;
};
export type PolicyWindowView = {
  id: number;
  window: PolicyWindow;
  paidMultiplierText: string | null;
  conversionRateText: string | null;
};
export type Schedule = { id: number; code: string; name: string; revision: number; availableFrom: string | null };
export const limitFields = [
  { key:"normalDayMinutes", label:"Ngày làm việc", max:2147483647 },
  { key:"scheduledDayOffMinutes", label:"Ngày nghỉ theo lịch", max:2147483647 },
  { key:"holidayMinutes", label:"Ngày lễ", max:2147483647 },
  { key:"weekMinutes", label:"Tuần", max:2147483647 },
  { key:"attendanceCycleMinutes", label:"Kỳ công", max:2147483647 },
  { key:"calendarMonthMinutes", label:"Tháng dương lịch", max:2400 },
  { key:"yearMinutes", label:"Năm dương lịch", max:18000 },
] as const;
export type Policy = {
  id: number; code: string; revision: number; name: string; effectiveFrom: string; effectiveTo: string | null;
  backdateDays: number; confirmationDeadlineMinutes: number; maxDetails: number; minDetailMinutes: number | null;
  limits: Record<typeof limitFields[number]["key"],number> & { evidenceAssetId: number | null };
  windows: PolicyWindowView[];
};

export function scheduleLabel(schedule: Schedule) {
  return `${schedule.name} · ${schedule.code} (v${schedule.revision})`;
}

export function windowTime(value: string) {
  return value.endsWith(":00") ? value.slice(0,5) : value;
}

export function policyStatus(policy: Policy,on: string) {
  if (policy.effectiveFrom > on) return "Sắp hiệu lực";
  return policy.effectiveTo && on >= policy.effectiveTo ? "Hết hiệu lực" : "Đang áp dụng";
}

export function conversionContexts(windows: PolicyWindow[]) {
  return Object.keys(dayLabels).filter((context) => windows.some((window) =>
    window.dayContext === context && window.compensationType === "COMPENSATORY_LEAVE"));
}

export function decimal(value: string) {
  const canonical = value.trim().replace(",",".");
  if (!/^\d{1,8}(\.\d{1,12})?$/.test(canonical) || Number(canonical) <= 0)
    throw Error("Tỷ lệ phải dương, tối đa 8 chữ số nguyên và 12 chữ số thập phân.");
  return canonical;
}

export function validatePolicyWindow(window: PolicyWindow, others: PolicyWindow[], minimum?: number | null) {
  const start = Math.round(timeSeconds(window.startTime)*1_000_000);
  const end = Math.round(timeSeconds(window.endTime)*1_000_000);
  if (!Number.isSafeInteger(start) || !Number.isSafeInteger(end) || start < 21600 * 1_000_000 ||
      end > 79200 * 1_000_000 || end <= start)
    throw Error("Khung giờ phải nằm trong 06:00–22:00, giờ kết thúc sau giờ bắt đầu.");
  if (minimum && end - start < minimum * 60 * 1_000_000)
    throw Error("Khung giờ ngắn hơn thời lượng tối thiểu của một khoảng.");
  if (others.some((other) => other.scheduleId === window.scheduleId && other.dayContext === window.dayContext &&
      other.compensationType === window.compensationType && Math.round(timeSeconds(other.startTime)*1_000_000) < end &&
      Math.round(timeSeconds(other.endTime)*1_000_000) > start))
    throw Error("Khung giờ chồng lên một khung cùng lịch, loại ngày và hình thức hưởng.");
}
