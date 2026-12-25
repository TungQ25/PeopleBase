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
import { componentName, componentSource, filterCatalog } from "../src/pages/payroll-policies/catalogData.ts";
import { assignmentRate, assignmentStatus, readAssignmentRate } from "../src/pages/payroll-policies/assignmentData.ts";

test("payroll access follows the specific read grant and its scope", () => {
  const path = "/payroll-policies";
  for (const [permission, scope, ok] of [
    ["view", "ORGANIZATION", true],
    ["view", "TEAM", false],
    ["view_compensation", "TEAM", true],
    ["view_compensation", "SELF", false],
    ["view_plan_assignment", "DEPARTMENT", true],
    ["manage_pay_component", "ORGANIZATION", true],
    ["manage_pay_component", "DEPARTMENT", false],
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
test("pay component search uses the displayed label and intersects group and source", () => {
  const entries = [
    { code:"MEAL_ALLOWANCE",direction:"EARNING",calculationMethod:"PER_ATTENDED_DAY",rateBased:true },
    { code:"PERSONAL_INCOME_TAX",direction:"DEDUCTION",calculationMethod:"CONFIRMED_EXTERNAL_AMOUNT",rateBased:false },
  ];
  assert.equal(componentName(entries[1]),"Thuế thu nhập cá nhân");
  assert.equal(componentName(entries[0]),"Ăn ca");
  assert.equal(componentSource(entries[0]),"assignment");
  assert.deepEqual(filterCatalog(entries," an ca ","EARNING","assignment"),[entries[0]]);
  assert.deepEqual(filterCatalog(entries,"meal_allowance","",""),[entries[0]]);
  assert.deepEqual(filterCatalog(entries,"meal_allowance","DEDUCTION",""),[]);
  assert.deepEqual(filterCatalog(entries,"thue","DEDUCTION","external"),[entries[1]]);
  assert.deepEqual(filterCatalog(entries,"thue","DEDUCTION","approval"),[]);
});
test("pay rates accept whole VND including explicit zero", () => {
  assert.equal(readRate("0"), 0);
  assert.equal(readRate("20000000"), 20000000);
  for (const text of ["", "-1", "1.1", "1e6", "9007199254740993", "12,000"])
    assert.throws(() => readRate(text));
  assert.equal(unit("MEAL_ALLOWANCE"), "ngày đủ điều kiện");
  assert.equal(unit("PHONE_ALLOWANCE"), "tháng");
});
test("compensation assignments retain exact VND and use an exclusive end date", () => {
  assert.equal(readAssignmentRate("0000"),"0");
  assert.equal(readAssignmentRate("900719925474099301"),"900719925474099301");
  assert.equal(assignmentRate("900719925474099301","BASE_SALARY"),"900.719.925.474.099.301 ₫ / tháng");
  for (const rate of ["", "-1", "1.1", "1e6", "12,000", "9999999999999999999"])
    assert.throws(() => readAssignmentRate(rate));
  const segment = { effectiveFrom:"2027-01-05", effectiveTo:"2027-02-01" };
  assert.equal(assignmentStatus(segment,"2027-01-04"),"Sắp hiệu lực");
  assert.equal(assignmentStatus(segment,"2027-01-05"),"Đang hiệu lực");
  assert.equal(assignmentStatus(segment,"2027-02-01"),"Hết hiệu lực");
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
test("allowance rates distinguish eligible days from monthly amounts", () => {
  for (const code of ["MEAL_ALLOWANCE", "TRANSPORT_ALLOWANCE"])
    assert.equal(assignmentRate("30000", code), "30.000 ₫ / ngày đủ điều kiện");
  for (const code of ["PHONE_ALLOWANCE", "POSITION_ALLOWANCE"])
    assert.equal(assignmentRate("150000", code), "150.000 ₫ / tháng");
});

test("an open successor takes over on the exclusive end of the previous assignment", () => {
  const previous = { effectiveFrom: "2028-02-01", effectiveTo: "2028-02-29" };
  const next = { effectiveFrom: "2028-02-29", effectiveTo: null };
  const active = day => [previous, next].filter(row => assignmentStatus(row, day) === "Đang hiệu lực");
  assert.deepEqual(active("2028-02-28"), [previous]);
  assert.deepEqual(active("2028-02-29"), [next]);
  assert.deepEqual(active("2029-01-01"), [next]);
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
