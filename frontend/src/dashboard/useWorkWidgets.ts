import { useAuth } from "../context/AuthContext";
import { navigationItems, navigationState } from "../routes/navigation";
import { useData } from "../pages/my-attendance/data";
import { date, label } from "../pages/my-attendance/format";
import type { Overview } from "../pages/my-attendance/types";
import type { Period } from "../pages/payroll/model";
import type { Step } from "../pages/leave-requests/data";
import type { AuthorizedDashboardResult } from "./widgets";

export function useWorkWidgets(): AuthorizedDashboardResult[] {
  const { account, can } = useAuth();
  function enabled(id: string) {
    const item = navigationItems.find((i) => i.id === id);
    return (
      !!item &&
      navigationState(
        account?.grants,
        item,
        undefined,
        account?.navigationContext,
        false,
      ) === "enabled"
    );
  }
  const attendance =
    enabled("my-attendance") && can("attendance.view", ["SELF"]);
  const payroll = enabled("payroll-management");
  const manager =
    enabled("leave-approvals") &&
    can("leave.approve_manager", ["TEAM"]) &&
    can("leave.view", ["TEAM"]);
  const { data: own } = useData<Overview>(
    attendance ? "/api/me/attendance/overview" : null,
  );
  const { data: periods } = useData<Period[]>(
    payroll ? "/api/payroll/periods?status=OPEN" : null,
  );
  const { data: queue } = useData<{ items: { step: Step }[] }>(
    manager ? "/api/leave/approval-queue" : null,
  );
  const results: AuthorizedDashboardResult[] = [];
  const context = (
    widgetId: string,
    permissionCode: string,
    scopeKey: string,
    scopeLabel: string,
  ) => ({
    widgetId,
    permissionCode,
    scopeKey,
    scopeLabel,
    resultKey: widgetId,
    destinationId: "source",
  });
  const personal = (id: string, permission: string) =>
    context(id, permission, "SELF", "Cá nhân");
  if (attendance) {
    results.push({
      ...personal("action.my-attendance.self", "attendance.view"),
      kind: "quick_action",
    });
    if (own && own.employeeId === account?.employeeId && own.today.attendance)
      results.push({
        ...personal("card.today-s-attendance.self", "attendance.view"),
        kind: "summary_card",
        value: label(own.today.attendance.status),
        detail: date(own.businessDate),
      });
  }
  if (enabled("my-leave") && can("leave.create", ["SELF"]))
    results.push({
      ...personal("action.request-leave.self", "leave.create"),
      kind: "quick_action",
    });
  if (enabled("my-overtime") && can("overtime.create", ["SELF"]))
    results.push({
      ...personal("action.request-overtime.self", "overtime.create"),
      kind: "quick_action",
    });
  if (periods)
    results.push({
      ...context(
        "card.payroll-period.role_default_scope",
        "payroll.view",
        "ORGANIZATION",
        "Toàn công ty",
      ),
      kind: "summary_card",
      value: periods.length,
    });
  if (
    queue?.items.some(
      ({ step: s }) =>
        s.assigned === account?.accountId &&
        !s.blocked &&
        !s.mine &&
        s.code === "MANAGER",
    )
  )
    results.push({
      ...context(
        "task.assigned-leave-ot-approvals.team",
        "leave.approve_manager",
        "TEAM",
        "Giao cho tôi",
      ),
      kind: "attention_item",
    });
  return results;
}
