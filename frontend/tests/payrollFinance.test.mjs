import assert from "node:assert/strict";
import { test } from "node:test";
import { money, id, roleGrant } from "../src/pages/payroll-finance/model.ts";
import { canOpenRoute } from "../src/routes/permissions.ts";
const grant = (permission, scope = "ORGANIZATION", source = "EXPLICIT_FINANCE") => ({ permission, scope, source });
test("Finance preserves integer VND and IDs beyond JavaScript safe precision", () => {
  assert.equal(money("900719925474099312345678"), "900.719.925.474.099.312.345.678 ₫");
  assert.equal(money("-20"), "-20 ₫");assert.equal(money("0"), "0 ₫");
  for (const absent of [null, undefined, 0, 100, "", "1.5", "Infinity", "NaN"]) assert.equal(money(absent), "—");
  assert.equal(id("9007199254740993"), "9007199254740993");for (const invalid of [0, 1, "0", "1e3", "../1", "-1"]) assert.equal(id(invalid), undefined);
});
test("Finance route uses the action's own nonSELF Role scope and preserves Core visibility", () => {
  for (const permission of ["payroll.view_payment", "payroll.view_adjustment"]) {
    for (const scope of ["TEAM", "DEPARTMENT", "ORGANIZATION"]) assert.equal(canOpenRoute([grant(permission, scope)], "payroll"), true);
    assert.equal(canOpenRoute([grant(permission, "SELF"), grant("organization.view")], "payroll"), false);
    for (const source of ["EMPLOYEE", "TEAM_MANAGER", "DEPARTMENT_MANAGER", "CEO", ""]) {
      assert.equal(roleGrant([grant(permission, "ORGANIZATION", source)], permission), false);
      assert.equal(canOpenRoute([grant(permission, "ORGANIZATION", source)], "payroll"), false);
    }
  }
  assert.equal(canOpenRoute([grant("payroll.pay")], "payroll"), false);
  assert.equal(canOpenRoute([grant("payroll.view", "ORGANIZATION")], "payroll"), true);
  assert.equal(canOpenRoute([grant("payroll.view", "DEPARTMENT")], "payroll"), false);
});
