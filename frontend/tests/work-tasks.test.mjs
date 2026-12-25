import assert from "node:assert/strict";
import { test } from "node:test";
import { canOpenPersonnelTasks, canOpenRoute, workTaskKinds } from "../src/routes/permissions.ts";
import { sourceTarget, taskDestination } from "../src/pages/my-tasks/model.ts";

const grant = (permission, scope = "TEAM") => ({ permission, scope });

test("work inbox requires source read and decision grants with non-self scopes", () => {
  const attendance = [grant("attendance.view"), grant("attendance.approve_missing_request")];
  const leave = [grant("leave.view"), grant("leave.approve_hr")];
  const overtime = [grant("overtime.view"), grant("overtime.approve")];
  assert.deepEqual(workTaskKinds([...attendance, ...leave, ...overtime]), ["ATTENDANCE", "LEAVE", "OVERTIME"]);
  for (const pair of [attendance, leave, overtime]) {
    assert.equal(canOpenRoute(pair, "tasks"), true);
    assert.equal(canOpenPersonnelTasks(pair), false);
    assert.equal(canOpenRoute(pair.slice(0,1), "tasks"), false);
    assert.equal(canOpenRoute(pair.slice(1), "tasks"), false);
    for (const self of [0, 1]) {
      const mixed = pair.map((item, index) => index === self ? { ...item, scope: "SELF" } : item);
      assert.deepEqual(workTaskKinds(mixed), []);
      assert.equal(canOpenRoute(mixed, "tasks"), false);
    }
    assert.equal(canOpenRoute(pair.map(item => ({...item, scope:"SELF"})), "tasks"), false);
  }
  assert.equal(canOpenRoute([grant("leave.view"), grant("leave.reroute")], "tasks"), false);
});

test("personnel-only tasks retain the existing personnel read and decision requirements", () => {
  const permissions = [grant("lifecycle.view"), grant("employee.view"), grant("personnel_change.decide_minor")];
  assert.equal(canOpenRoute(permissions, "tasks"), true);
  assert.equal(canOpenPersonnelTasks(permissions), true);
  assert.deepEqual(workTaskKinds(permissions), []);
  assert.equal(canOpenRoute(permissions.slice(1), "tasks"), false);
});

test("each task opens the exact source employee and request, with the active leave stage or OT month", () => {
  const source = { employee:{ id:7 }, requestId:42, firstDate:"2026-11-28" };
  const cases = [
    ["ATTENDANCE", "ATTENDANCE_REVIEW", "/attendance", "missing"],
    ["LEAVE", "MANAGER", "/leave-approvals", "manager"],
    ["LEAVE", "CEO_MANAGER_HR", "/leave-approvals", "manager"],
    ["LEAVE", "HR", "/leave-approvals", "hr"],
    ["OVERTIME", "OVERTIME_REVIEW", "/overtime", "approval"],
  ];
  for (const [kind, step, path, tab] of cases) {
    const url = new URL(taskDestination({...source,kind,step}), "http://localhost");
    assert.equal(url.pathname,path);
    assert.deepEqual(sourceTarget(url.searchParams), { employeeId:7, requestId:42 });
    assert.equal(url.searchParams.get(kind === "LEAVE" ? "stage" : "tab"), tab);
    if (kind === "LEAVE") assert.equal(url.searchParams.get("assigned"), "me");
    if (kind === "OVERTIME") assert.equal(url.searchParams.get("month"),"2026-11");
  }
  for (const id of ["0","-1","1e3","9007199254740993","1.5",""]) {
    assert.equal(sourceTarget(new URLSearchParams({employeeId:id,requestId:"42"})),undefined);
    assert.equal(sourceTarget(new URLSearchParams({employeeId:"7",requestId:id})),undefined);
  }
});
