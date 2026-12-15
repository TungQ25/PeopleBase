import test from "node:test";
import assert from "node:assert/strict";
import {
  canReadPayrollReport,
  canExportPayrollReport,
} from "../src/routes/permissions.ts";
import { postLoginPath } from "../src/routes/navigation.ts";
import { selectDashboardWidgets } from "../src/dashboard/widgets.ts";
const grant = (permission, scope = "TEAM") => ({ permission, scope });
const read = [
  "payroll.view",
  "payroll.view_report",
  "payroll.view_payslip",
].map((p) => grant(p));
test("payroll report and workbook require separate grants", () => {
  assert.ok(canReadPayrollReport(read));
  assert.equal(postLoginPath("/reports", read, null, false), "/reports");
  assert.equal(canExportPayrollReport(read), false);
  assert.equal(
    canExportPayrollReport([...read, grant("payroll.export", "SELF")]),
    false,
  );
  assert.ok(canExportPayrollReport([...read, grant("payroll.export")]));
  for (const missing of read) {
    const partial = read
      .filter((p) => p !== missing)
      .concat(grant(missing.permission, "SELF"), grant("payroll.export"));
    assert.equal(canExportPayrollReport(partial), false);
    assert.equal(postLoginPath("/reports", partial, null, false), "/dashboard");
  }
});
test("dashboard keeps zero, omits missing data and ignores mismatched destination grants", () => {
  const item = {
    widgetId: "card.payroll-period.role_default_scope",
    kind: "summary_card",
    permissionCode: "payroll.view",
    destinationId: "source",
    resultKey: "open",
    scopeKey: "ORGANIZATION",
    scopeLabel: "Toàn công ty",
    value: 0,
  };
  assert.equal(selectDashboardWidgets([]).summary.length, 0);
  assert.equal(
    selectDashboardWidgets([{ ...item, permissionCode: "payroll.export" }])
      .summary.length,
    0,
  );
  const { summary } = selectDashboardWidgets([item, item]);
  assert.equal(summary.length, 1);
  assert.equal(summary[0].value, 0);
  assert.equal(summary[0].to, "/payroll");
});
test("assigned leave links open the source queue only with view and approval rights", () => {
  const item = {
    widgetId: "task.assigned-leave-ot-approvals.team",
    kind: "attention_item",
    permissionCode: "leave.approve_manager",
    destinationId: "source",
    resultKey: "mine",
    scopeKey: "TEAM",
    scopeLabel: "Giao cho tôi",
  };
  const [link] = selectDashboardWidgets([item]).attention;
  assert.equal(link.to, "/leave-approvals?assigned=me");
  assert.equal(
    postLoginPath(link.to, [grant("leave.approve_manager")], null, false),
    "/dashboard",
  );
  assert.equal(
    postLoginPath(
      link.to,
      [grant("leave.approve_manager"), grant("leave.view")],
      null,
      false,
    ),
    link.to,
  );
});
