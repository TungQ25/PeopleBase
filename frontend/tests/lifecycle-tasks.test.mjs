import assert from "node:assert/strict";
import { test } from "node:test";
import { canReadLifecycleTasks, canOpenRoute } from "../src/routes/permissions.ts";
import { lifecycleSource, isTaskId, taskStates, taskActions } from "../src/pages/lifecycle-tasks/model.ts";
import { permissionLabel } from "../src/locale/permissions.ts";

const grant = (permission, scope) => ({permission, scope, source: "CUSTOM"});
test("SELF inbox requires the dedicated read grant and never derives it from progress", () => {
  assert.equal(canReadLifecycleTasks([grant("lifecycle_task.progress_self", "SELF")], true), false);
  assert.equal(canReadLifecycleTasks([grant("lifecycle_task.view_self", "ORGANIZATION")], true), false);
  const own = [grant("lifecycle_task.view_self", "SELF")];
  assert.equal(canReadLifecycleTasks(own, true), true);
  assert.equal(canReadLifecycleTasks(own, false), false);
  assert.equal(canOpenRoute(own, "tasks"), true);
});
test("managed inbox needs all three read prerequisites at nonSELF scope", () => {
  const codes = ["lifecycle_task.view", "lifecycle.view", "employee.view"];
  for (const missing of codes) assert.equal(canReadLifecycleTasks(codes.filter(p => p !== missing).map(p => grant(p, "ORGANIZATION")), false), false);
  for (const scope of ["TEAM", "DEPARTMENT", "ORGANIZATION"]) assert.equal(canReadLifecycleTasks(codes.map(p => grant(p, scope)), false), true);
  assert.equal(canReadLifecycleTasks(codes.map(p => grant(p, "SELF")), false), false);
});
test("inbox retains existing sources and cannot select an unauthorized source", () => {
  assert.equal(lifecycleSource(null, true, true, true), "personnel");
  assert.equal(lifecycleSource("work", true, true, true), "work");
  assert.equal(lifecycleSource("lifecycle", true, true, true), "lifecycle");
  assert.equal(lifecycleSource("lifecycle", true, true, false), "personnel");
  assert.equal(lifecycleSource("work", false, false, true), "lifecycle");
  assert.equal(lifecycleSource(null, false, false, false), undefined);
});
test("task IDs preserve bigint precision and reject invalid deep links", () => {
  for (const id of [null, "0", "-1", "1.5", "1e3", "1/x", "9223372036854775808"]) assert.equal(isTaskId(id), false);
  assert.equal(isTaskId("9007199254740993"), true);
  assert.equal(isTaskId("9223372036854775807"), true);
});
test("every approved task state action and permission has a Vietnamese label", () => {
  assert.equal(Object.keys(taskStates).length, 6);
  assert.equal(Object.keys(taskActions).length, 8);
  for (const action of ["view", "view_self", "manage", "progress_self", "verify", "waive", "cancel"])
    assert.notEqual(permissionLabel("lifecycle_task." + action), "lifecycle_task." + action);
});
