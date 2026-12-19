import { useState } from "react";
import { useData } from "../my-attendance/data";

export type Employee = { id: number; code: string; name: string; departmentName: string | null };
type Shift = {
  employee: Employee;
  slot: string;
  timezone: string;
  effectiveCheckIn: string | null;
  effectiveCheckOut: string | null;
  completion: string;
  presence: string;
  issueStatus: string;
  resultSource: "CURRENT" | "FINALIZED" | "UNAVAILABLE";
  late: boolean;
  earlyLeave: boolean;
};
type DailyOverview = {
  workDate: string;
  businessDate: string;
  summary: {
    scheduledShifts: number;
    calculatedShifts: number;
    attended: number | null;
    incomplete: number | null;
    excusedLeave: number | null;
    blockingIssues: number;
  };
  departments: { id: number; name: string }[];
  shifts: { items: Shift[]; total: number; size: number; page: number };
};
export function useDailyAttendance(revision: number, enabled: boolean) {
  const [filters, set] = useState({workDate: "", search: "", departmentId: "", slot: "", completion: "", presence: "", issue: ""});
  const [page, turn] = useState(0);
  const query = new URLSearchParams({page: String(page), size: "6"});
  for (const [key, value] of Object.entries(filters)) if (value) query.set(key, value);
  const {data, state} = useData<DailyOverview>(enabled ? "/api/attendance/daily-overview?" + query : null, revision);
  const [options, store] = useState<Pick<DailyOverview, "workDate" | "departments">>();
  if (data && options !== data) store(data);

  return {data, state, filters, page, turn, options,
    change: (key: keyof typeof filters, value: string) => {
      set(current => ({...current, [key]: value, ...(key === "workDate" ? {departmentId: ""} : {})}));
      turn(0);
    },
  };
}
