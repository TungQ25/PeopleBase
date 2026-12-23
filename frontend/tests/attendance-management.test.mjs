import test from "node:test";
import assert from "node:assert/strict";
import { reviewAllowed } from "../src/pages/attendance/rules.ts";
import { postLoginPath } from "../src/routes/navigation.ts";

test("manual entry and missing request permissions do not widen self-only attendance access", () => {
  const path = "/attendance?tab=missing";
  const grants = [
    { permission: "attendance.manual_entry", scope: "ORGANIZATION" },
    { permission: "attendance.create_missing_request", scope: "ORGANIZATION" },
  ];
  const view = { permission: "attendance.view", scope: "SELF" };
  assert.equal(postLoginPath(path, [...grants, view]), "/dashboard");
  assert.equal(postLoginPath(path, [{ ...view, scope: "ORGANIZATION" }]), path);
});

test("a refreshed exception decision invalidates the previous action without blocking the new one", () => {
  const previous = [{ action: "ATTENDANCE_CORRECTION", allowed: true, blocker: null }];
  const refreshed = [{ action: "MATCHED_TO_OVERTIME", allowed: true, blocker: null }];
  assert.equal(reviewAllowed(previous, "ATTENDANCE_CORRECTION"), true);
  assert.equal(reviewAllowed(refreshed, "ATTENDANCE_CORRECTION"), false);
  assert.equal(reviewAllowed(refreshed, "MATCHED_TO_OVERTIME"), true);
});

test("accept-incomplete is enabled only when V57 returns that exact eligible action", () => {
  assert.equal(reviewAllowed(undefined, "ACCEPT_AS_INCOMPLETE"), false);
  assert.equal(reviewAllowed([
    {action:"ACCEPT_AS_INCOMPLETE",allowed:false,blocker:"Cần kỳ đang rà soát"},
    {action:"ACKNOWLEDGED_NO_ACTION",allowed:true,blocker:null},
  ], "ACCEPT_AS_INCOMPLETE"), false);
  assert.equal(reviewAllowed([{action:"ACCEPT_AS_INCOMPLETE",allowed:true,blocker:null}], "ACCEPT_AS_INCOMPLETE"), true);
});
test("a blocked or unavailable option cannot be submitted", () => {
  for (const code of ["ATTENDANCE_CORRECTION","MATCHED_TO_OVERTIME","ACKNOWLEDGED_NO_ACTION"]) {
    assert.equal(reviewAllowed([],code), false);
    assert.equal(reviewAllowed([{action:code,allowed:false,blocker:"Nguồn đã thay đổi"}],code), false);
  }
});
