import { useState } from "react";
import { useAuth } from "../context/AuthContext";
import { navigationItems, navigationState } from "../routes/navigation";
import { canViewPeriods, nonSelfScopes, organizationScope } from "../routes/permissions";
import { useData } from "../pages/my-attendance/data";
import { date, label } from "../pages/my-attendance/format";
import type { Overview } from "../pages/my-attendance/types";
import { days, type AnnualBalance } from "../pages/leave-balances/annualData";
import type { Step } from "../pages/leave-requests/data";
import type { PeriodWorkspace } from "../pages/attendance/periodData";
import type { Period } from "../pages/payroll/model";
import { availableReports } from "../pages/reports/reportModel";
import { confirmedOvertime, todayAttendance } from "./workMetrics";
import type { AuthorizedDashboardResult } from "./widgets";

type LeaveOverview = { today: string; annual: AnnualBalance | null };
type OvertimeOverview = {
  businessDate: string;
  month: string;
  totals: { confirmedSeconds: number };
  confirmedIntervals: number;
};
type LeaveQueue = { items: { step: Step }[] };
type OvertimeQueue = { month: string; matchingRequests: number };

const personal = "Cá nhân";
const viewScope = "Phạm vi được cấp";
const assigned = "Giao cho tôi";
const monthLabel = (month: string) => month.split("-").reverse().join("/");

export function useWorkWidgets() {
  const { account, can } = useAuth();
  const [revision, reload] = useState(0);
  function enabled(id: string) {
    const item = navigationItems.find((entry) => entry.id === id);
    return !!item && item.availability === "implemented" && navigationState(
      account?.grants, item, undefined, account?.navigationContext, false,
    ) === "enabled";
  }

  const attendance = enabled("my-attendance") && can("attendance.view", ["SELF"]);
  const leave = enabled("my-leave");
  const overtime = enabled("my-overtime");
  const payroll = enabled("payroll-management");
  const leaveApproval = enabled("leave-approvals");
  const leaveManager = leaveApproval && can("leave.approve_manager", nonSelfScopes);
  const leaveHr = leaveApproval && can("leave.approve_hr", nonSelfScopes);
  const overtimeApproval = enabled("overtime-management")
    && can("overtime.view", nonSelfScopes) && can("overtime.approve", nonSelfScopes);
  const attendancePeriods = enabled("work-schedules") && canViewPeriods(account?.grants);

  const own = useData<Overview>(attendance ? "/api/me/attendance/overview" : null, revision);
  const balance = useData<LeaveOverview>(leave ? "/api/me/leave" : null, revision);
  const actual = useData<OvertimeOverview>(overtime ? "/api/me/overtime" : null, revision);
  const periods = useData<Period[]>(payroll ? "/api/payroll/periods?status=OPEN" : null, revision);
  const managerQueue = useData<LeaveQueue>(
    leaveManager ? "/api/leave/approval-queue?stage=MANAGER&mode=MINE" : null, revision,
  );
  const hrQueue = useData<LeaveQueue>(
    leaveHr ? "/api/leave/approval-queue?stage=HR&mode=MINE" : null, revision,
  );
  const overtimeQueue = useData<OvertimeQueue>(
    overtimeApproval ? "/api/overtime/management/approval-queue?limit=1" : null, revision,
  );
  const periodDesk = useData<PeriodWorkspace>(
    attendancePeriods ? "/api/attendance/periods/workspace?size=1" : null, revision,
  );
  const periodDate = periodDesk.data?.businessDate;
  const currentPeriods = useData<PeriodWorkspace>(
    periodDate ? "/api/attendance/periods/workspace?" + new URLSearchParams({
      from: periodDate, to: periodDate, size: "1",
    }) : null, revision,
  );

  const results: AuthorizedDashboardResult[] = [];
  const context = (widgetId: string, permissionCode: string, scopeLabel: string, scopeKey: string) => ({
    widgetId, permissionCode, scopeKey, scopeLabel, resultKey: widgetId, destinationId: "source",
  });
  const self = (id: string, permission: string) => context(id, permission, personal, "SELF");
  const scoped = (id: string, permission: string) => context(id, permission, viewScope, "verified-source");

  if (own.data && own.data.employeeId === account?.employeeId) {
    results.push({
      ...self("card.today-s-attendance.self", "attendance.view"),
      kind: "summary_card",
      ...todayAttendance(own.data),
    });
  }
  if (balance.data) {
    const annual = balance.data.annual;
    results.push({
      ...self("card.leave-balance.self", "leave.view"),
      kind: "summary_card",
      value: annual ? days(annual.available) : "Chưa mở quỹ",
      detail: annual
        ? `Từ ${date(annual.yearStart)} · Giữ chỗ ${days(annual.pending)}`
        : date(balance.data.today),
    });
  }
  if (actual.data) {
    const value = confirmedOvertime(actual.data.confirmedIntervals, actual.data.totals.confirmedSeconds);
    if (value !== undefined) results.push({
      ...self("card.confirmed-overtime.self", "overtime.view"),
      kind: "summary_card",
      value,
      detail: `Tháng ${monthLabel(actual.data.month)}`,
    });
  }
  const current = currentPeriods.data;
  if (current?.businessDate === periodDate && current?.periods.total === 1) {
    const item = current.periods.items[0];
    if (item) results.push({
      ...scoped("card.attendance-period.role_default_scope", "attendance.view"),
      kind: "summary_card",
      value: label(item.period.state),
      detail: `${item.cycle.code} · ${date(item.period.startDate)} – ${date(item.period.endDate)} · Phiên ${item.period.version}`,
    });
  }
  if (overtimeQueue.data && Number.isInteger(overtimeQueue.data.matchingRequests)) results.push({
    ...scoped("card.pending-ot-requests.team", "overtime.approve"),
    kind: "summary_card",
    value: overtimeQueue.data.matchingRequests,
    detail: `Tháng ${monthLabel(overtimeQueue.data.month)}`,
  });
  if (periods.data) results.push({
    ...context("card.payroll-period.role_default_scope", "payroll.view", viewScope, "ORGANIZATION"),
    kind: "summary_card",
    value: periods.data.length,
  });

  const hasAssignedLeave = (queue: LeaveQueue | undefined, codes: string[]) =>
    queue?.items.some(({ step }) =>
      step.assigned === account?.accountId && !step.mine && !step.blocked && codes.includes(step.code),
    );
  if (hasAssignedLeave(managerQueue.data, ["MANAGER", "CEO_MANAGER_HR"])) results.push({
    ...context("task.assigned-leave-ot-approvals.team", "leave.approve_manager", assigned, "assigned-manager"),
    kind: "attention_item",
  });
  if (hasAssignedLeave(hrQueue.data, ["HR"])) results.push({
    ...context("task.assigned-hr-approvals.role_default_scope", "leave.approve_hr", assigned, "assigned-hr"),
    kind: "attention_item",
  });
  if (overtimeQueue.data && overtimeQueue.data.matchingRequests > 0) results.push({
    ...scoped("task.assigned-leave-ot-approvals.team", "overtime.approve"),
    destinationId: "overtime",
    kind: "attention_item",
    detail: `Tháng ${monthLabel(overtimeQueue.data.month)}`,
  });

  if (attendance) results.push({ ...self("action.my-attendance.self", "attendance.view"), kind: "quick_action" });
  if (balance.data && can("leave.create", ["SELF"])) results.push({
    ...self("action.request-leave.self", "leave.create"), kind: "quick_action",
  });
  if (actual.data && can("overtime.create", ["SELF"])) results.push({
    ...self("action.request-overtime.self", "overtime.create"), kind: "quick_action",
  });
  if (enabled("payroll-policies") && can("payroll.view", organizationScope)) results.push({
    ...scoped("action.compensation-policies.role_default_scope", "payroll.view"), kind: "quick_action",
  });
  if (payroll && can("payroll.lock_input", organizationScope)) results.push({
    ...scoped("action.prepare-payroll.role_default_scope", "payroll.lock_input"), kind: "quick_action",
  });
  const report = enabled("reports") ? availableReports(account?.grants)[0] : undefined;
  if (report) {
    const permission = report === "payrollSummary" || report === "payrollBreakdown"
      ? "payroll.view_report" : report + ".view";
    results.push({
      ...scoped("action.view-reports.organization", permission), destinationId: permission, kind: "quick_action",
    });
  }

  const sources = [own, balance, actual, periods, managerQueue, hrQueue, overtimeQueue, periodDesk, currentPeriods];
  return {
    results,
    businessDate: own.data?.businessDate ?? balance.data?.today ?? actual.data?.businessDate ?? periodDate,
    loading: sources.some(source => source.state && !source.failed),
    failed: sources.some(source => source.failed && source.errorStatus !== 401 && source.errorStatus !== 403),
    retry: () => reload(value => value + 1),
  };
}
