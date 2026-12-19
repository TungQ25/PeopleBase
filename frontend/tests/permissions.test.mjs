import assert from "node:assert/strict";
import { test } from "node:test";
import { canOpenRoute, canViewPayrollHistory, hasGrant, organizationScope } from "../src/routes/permissions.ts";
import { postLoginPath } from "../src/routes/navigation.ts";

function grant(permission, scope) {
  return { permission, scope, source: "TEST" };
}

test("policy access and staff publication history use separate grants", () => {
  const config = [grant("payroll.view", "ORGANIZATION")];
  assert.equal(canOpenRoute(config, "payrollPolicies"), true);
  assert.equal(canViewPayrollHistory(config), false);
  assert.equal(canViewPayrollHistory([...config, grant("payroll.view_compensation", "ORGANIZATION")]), false);
  assert.equal(canViewPayrollHistory([...config, grant("payroll.view_payslip", "SELF")]), false);
  const scoped = [grant("payroll.view", "DEPARTMENT"), grant("payroll.view_payslip", "DEPARTMENT")];
  assert.equal(canViewPayrollHistory(scoped), true);
  assert.equal(canOpenRoute(scoped, "payrollPolicies"), true);
  assert.equal(canOpenRoute(scoped, "payroll"), false);
  assert.equal(canViewPayrollHistory([grant("payslip.view_self", "SELF")]), false);
});

test("sign-in only returns to internal destinations allowed by current grants", () => {
  for (const path of [undefined, null, 4, "https://example.test", "//example.test", "/unknown", "/login", "/employees\\evil"])
    assert.equal(postLoginPath(path, []), "/dashboard");
  assert.equal(postLoginPath("/profile", []), "/dashboard");
  assert.equal(postLoginPath("/profile", [grant("employee.view_self", "SELF")]), "/profile");
  assert.equal(postLoginPath("/accounts", [grant("employee.view", "ORGANIZATION")]), "/dashboard");
  assert.equal(postLoginPath("/employees/new", [grant("employee.create", "SELF")]), "/dashboard");
  assert.equal(postLoginPath("/employees/new", [grant("employee.create", "DEPARTMENT")]), "/employees/new");
  assert.equal(postLoginPath("/employees/12/edit", [grant("employee.view", "SELF")]), "/dashboard");
  assert.equal(postLoginPath("/employees/12/edit", [grant("employee.view", "SELF"), grant("employee.update", "SELF")]), "/employees/12/edit");
  assert.equal(postLoginPath("/employees/12?tab=profile", [grant("employee.view", "SELF")]), "/employees/12?tab=profile");
});

test("the role catalog requires an organization grant for role.view itself", () => {
  const grants = [grant("role.view", "DEPARTMENT"), grant("account.view", "ORGANIZATION")];
  assert.equal(canOpenRoute(grants, "access"), false);
  assert.equal(canOpenRoute(grants, "accounts"), true);
  assert.equal(canOpenRoute([...grants, grant("role.view", "ORGANIZATION")], "access"), true);
  assert.equal(hasGrant([grant("role.configure", "TEAM"), ...grants], "role.configure", organizationScope), false);
});

test("organization catalog routes reflect the separate department and position policies", () => {
  const manager = [grant("employee.view", "TEAM")];
  assert.equal(canOpenRoute(manager, "departments"), true);
  assert.equal(canOpenRoute(manager, "positions"), false);
  assert.equal(canOpenRoute([grant("organization.view", "SELF")], "departments"), false);
  assert.equal(canOpenRoute([grant("organization.view", "ORGANIZATION")], "positions"), true);
  assert.equal(canOpenRoute([grant("employee.create", "DEPARTMENT")], "positions"), true);
});

test("employee creation needs a scope that can cover a new employee", () => {
  assert.equal(canOpenRoute([grant("employee.create", "SELF"), grant("employee.view", "ORGANIZATION")], "addEmployee"), false);
  assert.equal(canOpenRoute([grant("employee.create", "DEPARTMENT")], "addEmployee"), true);
});

const catalogGrants = [grant("role.view", "DEPARTMENT"), grant("account.view", "ORGANIZATION")];
const managerGrants = [grant("employee.view", "TEAM")];

for (const [scenario, route, grants, expected] of [
  ["a department role reader cannot borrow the account scope", "access", catalogGrants, false],
  ["account access still uses its own grant", "accounts", catalogGrants, true],
  ["organization role readers can open the catalog", "access",
    [...catalogGrants, grant("role.view", "ORGANIZATION")], true],
  ["a team employee reader can see departments", "departments", managerGrants, true],
  ["a team employee reader cannot see positions", "positions", managerGrants, false],
  ["self scope cannot list departments", "departments", [grant("organization.view", "SELF")], false],
  ["organization readers can see positions", "positions", [grant("organization.view", "ORGANIZATION")], true],
  ["department creators can select positions", "positions", [grant("employee.create", "DEPARTMENT")], true],
  ["self creation cannot borrow the employee reader scope", "addEmployee",
    [grant("employee.create", "SELF"), grant("employee.view", "ORGANIZATION")], false],
  ["department scope supports employee creation", "addEmployee", [grant("employee.create", "DEPARTMENT")], true],
]) {
  test(scenario, () => {
    const allowed = canOpenRoute(grants, route);

    assert.equal(allowed, expected);
  });
}

test("team role configuration cannot borrow an unrelated organization scope", () => {
  const grants = [grant("role.configure", "TEAM"), ...catalogGrants];

  assert.equal(hasGrant(grants, "role.configure", organizationScope), false);
});
