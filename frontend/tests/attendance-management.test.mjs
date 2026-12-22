import test from "node:test";
import assert from "node:assert/strict";
import {reviewOptions} from "../src/pages/attendance/rules.ts";
const active = { state: "OPEN", blocking: true, code: "INCOMPLETE" };
test("only incomplete issues support accepting a missing punch", () => {
  assert.deepEqual(reviewOptions(active), ["ACCEPT_AS_INCOMPLETE"]);
  assert.deepEqual(reviewOptions({...active,code:"LEAVE_ATTENDANCE_CONFLICT"}), ["ATTENDANCE_CORRECTION"]);
  assert.deepEqual(reviewOptions({...active,code:"UNMATCHED"}), ["ACKNOWLEDGED_NO_ACTION","ATTENDANCE_CORRECTION","MATCHED_TO_OVERTIME"]);
});
test("closed, advisory, source-owned and unknown issues have no review command", () => {
  for (const change of [{state:"RESOLVED"},{blocking:false},{code:"PENDING_MISSING_ATTENDANCE"},{code:"UNKNOWN"}]) {
    assert.deepEqual(reviewOptions({...active,...change}), []);
  }
});
