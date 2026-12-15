import {test} from "node:test";
import assert from "node:assert/strict";
import {navigationItems, navigationState, postLoginPath} from "../src/routes/navigation.ts";
const level = navigationItems.find(i => i.id === "management-levels");
const read = [{permission: "role.view", scope: "ORGANIZATION", source: "DELEGATED_CUSTOM_SOURCE"}];
test("UI35 is implemented and read authority remains independent of configure authority", () => {
  assert.equal(level.availability, "implemented");
  assert.equal(navigationState(read, level), "enabled");
  for (const grants of [[], [{permission: "management_level.configure", scope: "ORGANIZATION"}], [{permission:"role.view",scope:"TEAM"},{permission:"account.view",scope:"ORGANIZATION"}]]) assert.equal(navigationState(grants, level), "hidden");
});
test("UI35 restores validated internal detail/editor/matrix/audit routes under the existing read guard", () => {
  for (const path of ["/management-levels/matrix", "/management-levels/audit", ...["EMPLOYEE","TEAM_MANAGER","DEPARTMENT_MANAGER","CEO"].flatMap(l => [`/management-levels/${l}`, `/management-levels/${l}/edit`])]) {
    assert.equal(postLoginPath(path,read),path);
    assert.equal(postLoginPath(path,[]),"/dashboard");
  }
  for(const path of ["//management-levels/CEO", "/management-levels/CEO/delete", "/management-levels/OWNER/edit", "/management-levels/CEO\\edit", "/management-levels/%43EO/edit"]) assert.equal(postLoginPath(path,read),"/dashboard");
});
