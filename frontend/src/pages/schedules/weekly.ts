import type { Slot } from "./data";
import type { Shift } from "./Shifts";

export const weekdays = [1, 2, 3, 4, 5, 6] as const;
export type Day = { weekday: number; slot: Slot; shiftId: number };

export function shiftRevisionOn(shift: Shift, day: string) {
  const matches = shift.revisions.filter(
    (revision) =>
      revision.effectiveFrom <= day &&
      (!revision.effectiveTo || day < revision.effectiveTo),
  );
  return matches.length === 1 ? matches[0] : undefined;
}

type Interval = { startTime: string; endTime: string };
const slotOrder = { MORNING_SHIFT: 0, AFTERNOON_SHIFT: 1 };

function seconds(value: string) {
  const [hour, minute, second = 0] = value.split(":").map(Number);
  return hour * 3600 + minute * 60 + second;
}

export function weeklyHours(days: Day[], intervals: ReadonlyMap<number, Interval>) {
  const workingDays: number[] = [];
  for (const weekday of weekdays) {
    const slots = days
      .filter((day) => day.weekday === weekday)
      .sort((a, b) => slotOrder[a.slot] - slotOrder[b.slot]);
    if (!slots.length) continue;
    let total = 0;
    let previousEnd = 0;
    for (const slot of slots) {
      const interval = intervals.get(slot.shiftId);
      if (!interval) return null;
      const start = seconds(interval.startTime);
      const end = seconds(interval.endTime);
      if (!(start >= previousEnd && end > start)) return null;
      total += end - start;
      previousEnd = end;
    }
    workingDays.push(total);
  }
  return {
    daily: [...new Set(workingDays)].sort((a, b) => a - b),
    weekly: workingDays.reduce((total, duration) => total + duration, 0),
  };
}
