import test from "node:test";
import assert from "node:assert/strict";
import { canReadFinanceReport, financeReportPermissions, reportId, financeReportPath, financeReportDrilldown,
  parseFinanceReportSource, matchesFinanceReportSource } from "../src/pages/reports/financeReportModel.ts";
const grants = financeReportPermissions.map(permission => ({ permission, scope: "ORGANIZATION", source: "FINANCE_CUSTOM" }));
test("Finance report requires all four explicit nonSELF Role grants", () => {
  assert.equal(canReadFinanceReport(grants), true);
  for (const permission of financeReportPermissions) {
    const others = grants.filter(g => g.permission !== permission);
    for (const denied of [[], [{ permission, scope: "SELF", source: "FINANCE_CUSTOM" }], [{ permission, scope: "ORGANIZATION", source: "CEO" }]])
      assert.equal(canReadFinanceReport([...others, ...denied]), false);
  }
  for (const scope of ["TEAM", "DEPARTMENT", "ORGANIZATION"])
    assert.equal(canReadFinanceReport(grants.map(g => ({ ...g, scope }))), true);
});
test("Report IDs retain bigint precision and request bounds are strict", () => {
  assert.equal(reportId("9223372036854775807"), true);
  assert.equal(new URL(financeReportPath("9007199254740993", 2), "https://test.invalid").searchParams.get("periodId"), "9007199254740993");
  for (const id of [null, "", "0", "01", "-1", "1e3", "9223372036854775808", "1&employeeId=2"]) assert.equal(reportId(id), false);
  for (const page of [-1, 1.2, NaN, 2147483648]) assert.equal(financeReportPath("1", page), undefined);
});
const source = { payslipId: "9007199254740993", periodId: "2", runId: "3", runVersion: "4", snapshotId: "5", snapshotVersion: "6", nativeVersion: "a".repeat(64) };
test("Drill-down contains only pinned source identities, never an employee name or amounts", () => {
  const link = financeReportDrilldown({ ...source, employeeName: "PRIVATE", outstanding: { amount: "999" } });
  assert.equal(link.includes("PRIVATE"), false); assert.equal(link.includes("outstanding"), false);
  const params = new URL(link, "https://test.invalid").searchParams;
  assert.deepEqual(parseFinanceReportSource(params), source);
  for (const key of Object.keys(source)) {
    const invalid = new URLSearchParams(params); invalid.delete(key);
    assert.equal(parseFinanceReportSource(invalid), null);
  }
  assert.equal(parseFinanceReportSource(new URLSearchParams()), undefined);
});
test("Every exact period/run/snapshot/native revision must still match before source details render", () => {
  const value = { id: source.payslipId, period_id: "2", run_id: "3", run_version: 4, snapshot_id: "5", snapshot_version: 6, version: source.nativeVersion };
  assert.equal(matchesFinanceReportSource(source, value), true);
  for (const key of Object.keys(value)) assert.equal(matchesFinanceReportSource(source, { ...value, [key]: "changed" }), false);
});
