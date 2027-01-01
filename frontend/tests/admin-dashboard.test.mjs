import test from "node:test";
import assert from "node:assert/strict";
import catalog from "../src/dashboard/widgetCatalog.json" with { type: "json" };
import { adminDashboardSources, adminDashboardResults, validAccountSummary, validLevels, dashboardAccountStatus, dashboardRoleActive } from "../src/dashboard/adminMetrics.ts";
import { selectDashboardWidgets } from "../src/dashboard/widgets.ts";
const grant = (permission, scope = "ORGANIZATION") => ({ permission, scope, source: "SYSTEM_OWNER" });
const owner = { accountType: "SYSTEM_OWNER", grants: [grant("account.view"), grant("role.view")] };
const data = { accounts: { summary: { total: 17, active: 9, pendingActivation: 3, locked: 2, disabled: 3 } },
  roles: { summary: { active: 5 } }, levels: { levels: [{ code: "EMPLOYEE" }, { code: "TEAM_MANAGER" }, { code: "DEPARTMENT_MANAGER" }, { code: "CEO" }] } };
test("IAM widgets require the SYSTEM_OWNER account context and organization read grant", () => {
  assert.deepEqual(adminDashboardSources(owner), { accounts: true, roles: true });
  assert.deepEqual(adminDashboardResults({ ...owner, accountType: "MEMBER", roles: ["SYSTEM_OWNER"] }, data), []);
  for (const scope of ["SELF", "TEAM", "DEPARTMENT"]) assert.deepEqual(adminDashboardResults({ ...owner, grants: owner.grants.map(g => ({ ...g, scope })) }, data), []);
  assert.deepEqual(adminDashboardResults(null, data), []);
});
test("The six metrics and three read links use real source values and exact destinations", () => {
  const results = adminDashboardResults(owner, data), selected = selectDashboardWidgets(results);
  assert.equal(results.length, 9); assert.equal(selected.summary.length, 6); assert.equal(selected.actions.length, 3);
  const card = id => results.find(r => r.widgetId.includes(id));
  assert.equal(card("total-accounts").value, 17); assert.equal(card("active-accounts").value, 9);
  assert.equal(card("pending-activation").value, 3); assert.equal(card("locked-accounts").value, 2);
  assert.equal(card("card.management-levels").value, 4); assert.equal(card("active-roles").value, 5);
  assert.ok(selected.summary.some(r => r.to === "/accounts?status=ACTIVE"));
  assert.ok(selected.summary.some(r => r.to === "/accounts?status=LOCKED"));
  assert.ok(selected.summary.some(r => r.to === "/access?active=true"));
});
test("Missing, invalid or incomplete sources never become zero or an enabled shortcut", () => {
  assert.deepEqual(adminDashboardResults(owner, {}), []);
  for (const active of [null, -1, NaN, Infinity, 9007199254740992]) {
    assert.equal(validAccountSummary({ ...data.accounts.summary, active }), false);
    assert.equal(adminDashboardResults(owner, { accounts: { summary: { ...data.accounts.summary, active } } }).length, 0);
  }
  assert.equal(validAccountSummary({ ...data.accounts.summary, total: 20 }), false);
  assert.equal(validLevels({ levels: [null] }), false);
  assert.equal(validLevels({ levels: [{ code: "CEO" }, { code: "CEO" }] }), false);
  assert.equal(adminDashboardResults(owner, { roles: { summary: { active: undefined } } }).length, 0);
  assert.equal(adminDashboardResults(owner, { accounts: { summary: { total: 0, active: 0, pendingActivation: 0, locked: 0, disabled: 0 } } }).filter(r => r.kind === "summary_card").length, 4);
});
test("Revocation removes old source results even when their payload still exists", () => {
  assert.deepEqual(adminDashboardResults({ ...owner, grants: [] }, data), []);
  const results = adminDashboardResults({ ...owner, grants: [grant("role.view")] }, data);
  assert.ok(results.every(r => r.permissionCode === "role.view"));
  assert.equal(results.length, 4);
});
test("Drill-down filters are strict and keep the same persisted-status definition", () => {
  for (const status of ["ACTIVE", "PENDING_ACTIVATION", "LOCKED", "DISABLED"]) assert.equal(dashboardAccountStatus(status), status);
  assert.equal(dashboardAccountStatus(null), undefined);assert.equal(dashboardAccountStatus("active"), null);
  assert.equal(dashboardAccountStatus("ACTIVE&scope=ALL"), null);
  assert.equal(dashboardRoleActive("true"), "true");assert.equal(dashboardRoleActive("false"), "false");
  assert.equal(dashboardRoleActive(null), "");assert.equal(dashboardRoleActive("1"), null);
});
test("Nine accepted IAM bindings remain while four newly approved report bindings open; undefined formulas stay closed", () => {
  assert.equal(catalog.widgets.length, 105);assert.equal(catalog.widgets.filter(w => w.binding != null).length, 27);
  for (const id of ["card.team-headcount.team", "card.workforce-changes.organization", "card.kpi-progress.self", "card.pending-actual-join.role_default_scope"])
    assert.equal(catalog.widgets.find(w => w.id === id).binding, null);
});
