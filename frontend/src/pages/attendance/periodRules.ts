export type Period = {
  id: number;
  cycleId: number;
  startDate: string;
  endDate: string;
  state: "OPEN" | "REVIEWING" | "FINALIZED" | "REOPENED";
  version: number;
  currentFinalizedVersionNo: number | null;
};
export type CycleInclusion = {
  id: number;
  scheduleId: number;
  effectiveFrom: string;
  effectiveTo: string | null;
};
export type Cycle = {
  id: number;
  code: string;
  revisionNo: number;
  startDay: number;
  endDay: number | null;
  endMonthOffset: number;
  effectiveFrom: string;
  effectiveTo: string | null;
  organizationSettingsId: number;
  businessTimezone: string;
  createdById: number | null;
  createdAt: string;
  inclusions: CycleInclusion[];
};
export function cycleEnd(c: Cycle, start: string) {
  if (!start || Number(start.slice(-2)) !== c.startDay)
    throw new Error("Ngày bắt đầu phải là ngày " + c.startDay + " của tháng.");
  const month = new Date(start.slice(0, 7) + "-01T00:00:00Z");
  month.setUTCMonth(month.getUTCMonth() + 1 + c.endMonthOffset, 0);
  if (c.endDay && c.endDay > month.getUTCDate())
    throw new Error("Tháng kết thúc không có ngày " + c.endDay + ".");
  if (c.endDay) month.setUTCDate(c.endDay);
  const end = month.toISOString().slice(0, 10);
  if (
    start < c.effectiveFrom ||
    end < start ||
    (c.effectiveTo && end >= c.effectiveTo)
  )
    throw new Error("Cả kỳ phải nằm trong hiệu lực chu kỳ.");
  return end;
}
export function reconcileDates(
  p: Period,
  from: string,
  last: string,
  today: string,
) {
  if (
    !from ||
    !last ||
    from > last ||
    from < p.startDate ||
    last > p.endDate ||
    last > today
  )
    throw new Error(
      "Chọn khoảng trong kỳ, từ ngày đầu đến ngày cuối, không gồm ngày tương lai.",
    );
  const end = new Date(last + "T00:00:00Z");
  end.setUTCDate(end.getUTCDate() + 1);
  return { from, to: end.toISOString().slice(0, 10) };
}

export function canPublish(
  p: Period,
  check: {
    periodId: number;
    state: string;
    version: number;
    ready: boolean;
    reasons: string[];
    blockedEmployees: unknown[];
  },
) {
  return (
    p.state === "REVIEWING" &&
    check.periodId === p.id &&
    check.state === p.state &&
    check.version === p.version &&
    check.ready &&
    !check.reasons.length &&
    !check.blockedEmployees.length
  );
}
