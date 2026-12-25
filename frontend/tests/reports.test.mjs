import test from "node:test";
import assert from "node:assert/strict";
import {
  canReadPayrollReport,
  canExportPayrollReport,
} from "../src/routes/permissions.ts";
import { postLoginPath } from "../src/routes/navigation.ts";
import { selectDashboardWidgets } from "../src/dashboard/widgets.ts";
import { availableReports, positiveId, reportAccessState, workRange } from "../src/pages/reports/reportModel.ts";
import { attendanceCounts, leaveDays, matchesWorkWindow, reportDuration, reportMinutes } from "../src/pages/reports/workReportModel.ts";
import { matchesReportPayslip, sameReportRun } from "../src/pages/reports/payrollReportModel.ts";
const grant = (permission, scope = "TEAM") => ({ permission, scope });
test("report pages and payslip provenance stay bound to the approved snapshot", () => {
  const h = { periodId: 1, runId: 2, runVersion: 3, snapshotVersion: 4, currency: "VND" };
  const row = { employeeId: 5, payslipId: 6 };
  const v = { ...h, ...row, selected: true, complete: true, runStatus: "APPROVED" };
  assert.ok(sameReportRun(h, h));
  assert.equal(sameReportRun(h, { ...h, currency: "USD" }), false);
  assert.ok(matchesReportPayslip(h, row, v));
  for (const change of [{ runId: 9 }, { snapshotVersion: 9 }, { periodId: 9 }, { runVersion: 9 }]) {
    assert.equal(sameReportRun(h, { ...h, ...change }), false);
    assert.equal(matchesReportPayslip(h, row, { ...v, ...change }), false);
  }
  for (const change of [{ employeeId: 9 }, { payslipId: 9 }, { selected: false }, { complete: false }, { runStatus: "SUPERSEDED" }]) {
    assert.equal(matchesReportPayslip(h, row, { ...v, ...change }), false);
  }
});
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
test("report catalog only shows the authorized sources and keeps both payroll views behind the same gate", () => {
  assert.deepEqual(availableReports(), []);
  assert.deepEqual(availableReports([grant("attendance.view", "SELF"), grant("employee.view")]), []);
  assert.deepEqual(availableReports([grant("leave.view"), grant("overtime.view", "SELF")]), ["leave"]);
  assert.deepEqual(availableReports([...read, grant("attendance.view")]), ["attendance", "payrollSummary", "payrollBreakdown"]);
  assert.deepEqual(availableReports([grant("payroll.export"), ...read.slice(0, 2)]), []);
});
test("report filters preserve inclusive work dates and reject ambiguous identifiers", () => {
  assert.equal(positiveId("13"), 13);
  for (const value of ["", "0", "-1", "1e2", "13.5", "9007199254740993"]) assert.equal(positiveId(value), null);
  assert.ok(workRange("attendance", "2026-01-01", "2026-01-31"));
  assert.ok(workRange("leave", "2028-02-29", "2028-02-29"));
  assert.ok(workRange("leave", "2028-02-01", "2028-03-02"));
  assert.equal(workRange("leave", "2028-03-02", "2028-02-01"), false);
  assert.equal(workRange("overtime", "2026-01-01", "2026-02-01"), false);
  assert.equal(workRange("leave", "2026-02-29", "2026-03-01"), false);
  assert.equal(workRange("attendance", "9999-12-31", "9999-12-31"), false);
});
test("restricted and incomplete sources are never presented as an authorized empty result", () => {
  assert.equal(reportAccessState(401), "restricted");
  assert.equal(reportAccessState(403), "restricted");
  assert.equal(reportAccessState(409), "incomplete");
  assert.equal(reportAccessState(404), "unavailable");
  assert.equal(reportAccessState(503), "unavailable");
});
test("attendance counts preserve independent requirement, completion and result", () => {
  assert.deepEqual(attendanceCounts([
    { requirement: "REQUIRED", completion: "COMPLETE", presence: "ATTENDED" },
    { requirement: "REQUIRED", completion: "INCOMPLETE", presence: "ATTENDED" },
    { requirement: "REQUIRED", completion: "NO_ATTENDANCE", presence: "ABSENT" },
    { requirement: "NOT_REQUIRED", completion: "NO_ATTENDANCE", presence: "NOT_REQUIRED" },
    { requirement: "NOT_REQUIRED", completion: "NO_ATTENDANCE", presence: "EXCUSED_LEAVE" },
  ]), { calculated: 5, attended: 1, incomplete: 1, excused: 1 });
});
test("leave coverage and overtime display preserve valid zero and unknown values", () => {
  assert.equal(leaveDays([{ unit: "DAY" }, { unit: "MORNING_SHIFT" }, { unit: "AFTERNOON_SHIFT" }]), 2);
  assert.equal(leaveDays([{ unit: "UNKNOWN" }]), null);
  assert.equal(leaveDays([]), 0);
  assert.equal(reportMinutes(null), "—");
  assert.equal(reportMinutes(90), "1,5");
  assert.equal(reportDuration(null), "Chưa có dữ liệu");
  assert.equal(reportDuration(0), "0 phút");
  assert.equal(reportDuration(13500), "3 giờ 45 phút");
  assert.equal(reportDuration(3599.9), "1 giờ 0 phút");
});
test("report data is bound to the requested employee and dates", () => {
  const expected = { employeeId: 15, from: "2026-12-18", to: "2026-12-24" };
  const window = { ...expected, observedAt: "2026-12-24T00:00:00Z" };
  assert.ok(matchesWorkWindow(window, expected));
  assert.equal(matchesWorkWindow({ ...window, employeeId: 16 }, expected), false);
  assert.equal(matchesWorkWindow({ ...window, to: "2026-12-23" }, expected), false);
  assert.equal(matchesWorkWindow({ ...window, observedAt: "" }, expected), false);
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
  assert.equal(summary[0].to, "/payroll?status=OPEN");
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
