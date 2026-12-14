import test from "node:test";
import assert from "node:assert/strict";
import { navigationItems, navigationState, postLoginPath, visibleNavigation } from "../src/routes/navigation.ts";

const item = id => navigationItems.find(entry => entry.id === id);
const grant = (permission, scope = "SELF") => ({ permission, scope });

test("reports use source permissions with management scope", () => {
  assert.equal(item("reports").uiId, "UI-33");
  for (const source of ["attendance", "leave", "overtime"]) {
    assert.equal(postLoginPath("/reports", [grant(source + ".view","TEAM")], null, false), "/reports");
    assert.equal(postLoginPath("/reports", [grant(source + ".view","SELF")], null, false), "/dashboard");
  }
  assert.equal(postLoginPath("/reports", [grant("payroll.view","ORGANIZATION")], null, false), "/dashboard");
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
