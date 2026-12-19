import test from "node:test";
import assert from "node:assert/strict";
import { reviewAllowed } from "../src/pages/attendance/rules.ts";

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
