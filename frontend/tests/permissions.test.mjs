import assert from "node:assert/strict";
import { test } from "node:test";
import { canOpenRoute, hasGrant, organizationScope } from "../src/routes/permissions.ts";

function grant(permission, scope) {
  return { permission, scope, source: "TEST" };
}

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
