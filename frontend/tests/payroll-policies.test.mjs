import test from "node:test";
import assert from "node:assert/strict";
import {
  readRate,
  unit,
  validatePeriod,
  contains,
  latest,
} from "../src/pages/payroll-policies/model.ts";
import { postLoginPath } from "../src/routes/navigation.ts";

test("payroll access follows the specific read grant and its scope", () => {
  const path = "/payroll-policies";
  for (const [permission, scope, ok] of [
    ["view", "ORGANIZATION", true],
    ["view", "TEAM", false],
    ["view_compensation", "TEAM", true],
    ["view_compensation", "SELF", false],
    ["view_plan_assignment", "DEPARTMENT", true],
    ["manage_pay_component", "ORGANIZATION", true],
    ["manage_compensation", "TEAM", false],
    ["run", "ORGANIZATION", false],
  ])
    assert.equal(
      postLoginPath(
        path,
        [{ permission: "payroll." + permission, scope }],
        null,
        false,
      ),
      ok ? path : "/dashboard",
    );
});
test("pay rates accept whole VND including explicit zero", () => {
  assert.equal(readRate("0"), 0);
  assert.equal(readRate("20000000"), 20000000);
  for (const text of ["", "-1", "1.1", "1e6", "9007199254740993", "12,000"])
    assert.throws(() => readRate(text));
  assert.equal(unit("MEAL_ALLOWANCE"), "ngày đủ điều kiện");
  assert.equal(unit("PHONE_ALLOWANCE"), "tháng");
});
test("source policy covers the whole interval including open ends", () => {
  const s = { effectiveFrom: "2027-01-01", effectiveTo: "2027-02-01" };
  assert.ok(contains(s, s));
  assert.ok(!contains(s, { ...s, effectiveTo: null }));
  assert.ok(!contains(s, { ...s, effectiveFrom: "2026-12-31" }));
  assert.ok(!contains(s, { ...s, effectiveTo: "2027-02-02" }));
  assert.ok(contains({ ...s, effectiveTo: null }, s));
  assert.throws(() => validatePeriod(s.effectiveFrom, s.effectiveFrom));
  assert.throws(() => validatePeriod(s.effectiveTo, s.effectiveFrom));
  validatePeriod(s.effectiveFrom, null);
});
test("version checks use the latest version of the selected plan only", () => {
  const rows = [
    { planCode: "A", versionNo: 3 },
    { planCode: "B", versionNo: 7 },
    { planCode: "A", versionNo: 1 },
  ];
  assert.equal(latest(rows, "A"), 3);
  assert.equal(latest(rows, "NEW"), 0);
});
