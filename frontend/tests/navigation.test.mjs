import test from "node:test";
import assert from "node:assert/strict";
import { navigationItems, navigationState, postLoginPath, visibleNavigation } from "../src/routes/navigation.ts";

const item = id => navigationItems.find(entry => entry.id === id);
const grant = (permission, scope = "SELF") => ({ permission, scope });

test("design IDs do not promote preview routes to live pages", () => {
  const grants = [grant("payroll.view", "ORGANIZATION")];
  for (const [id, uiId] of [["payroll-policies", "UI-31"], ["reports", "UI-33"]]) {
    const entry = item(id);
    assert.equal(entry.uiId, uiId);
    assert.equal(navigationState(grants, entry, undefined, null, false), "hidden");
    assert.equal(navigationState(grants, entry, undefined, null, true), "enabled");
    assert.equal(navigationState(grants, {...entry, availability:"implemented"}, undefined, null, true), "hidden");
    assert.equal(postLoginPath(entry.to, grants, null, false), "/dashboard");
  }
});

test("self visibility requires linked employee, management needs scope on the same grant", () => {
  const grants = [grant("attendance.view"), grant("leave.view", "ORGANIZATION")];
  assert.equal(postLoginPath("/my-attendance", grants), "/dashboard");
  const context = {linkedEmployee:true, personalWorkflowsSupported:false};
  assert.equal(postLoginPath("/my-attendance", grants, context), "/my-attendance");
  assert.equal(postLoginPath("/attendance", grants, context), "/dashboard");
  assert.equal(postLoginPath("/attendance", [grant("attendance.view","TEAM")]), "/attendance");
  assert.equal(postLoginPath("/my-leave", [grant("leave.view")], context, true), "/dashboard");
  assert.equal(visibleNavigation([], context).some(section => section.items.some(i => i.id === "attendance")), false);
});
