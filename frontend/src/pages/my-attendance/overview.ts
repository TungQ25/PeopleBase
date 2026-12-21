import { nextDate } from "./format.ts";
import type { Overview, Period } from "./types.ts";

type DateRange = Pick<Overview, "from" | "to">;
export type OverviewSelection =
  | { kind: "period"; id: number; dates: DateRange }
  | { kind: "custom"; dates: DateRange };

export function selectPeriod(period: Period): OverviewSelection {
  return {
    kind: "period",
    id: period.id,
    dates: { from: period.startDate, to: nextDate(period.endDate) },
  };
}

export function sameDates(first: DateRange, second: DateRange) {
  return first.from === second.from && first.to === second.to;
}

export function displayedPeriod(
  data: Pick<Overview, "from" | "to" | "businessDate" | "periods">,
  selection?: OverviewSelection,
) {
  if (selection?.kind === "custom") return undefined;
  return data.periods.find(period =>
    sameDates(selectPeriod(period).dates, data) &&
    (selection ? period.id === selection.id :
      period.startDate <= data.businessDate && period.endDate >= data.businessDate),
  );
}
