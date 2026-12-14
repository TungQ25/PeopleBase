import test from "node:test";
import assert from "node:assert/strict";
import { canCorrect } from "../src/pages/leave-requests/rules.ts";

test("only approved elapsed dates without warnings or pending steps permit correction", () => {
  const today = "2026-12-14";
  const eligible = (status="APPROVED", date="2026-12-13", warnings=[], steps=0) =>
    canCorrect(status, date, today, warnings, steps);
  assert.equal(eligible(), true);
  assert.equal(eligible("CANCELLED"), false);
  assert.equal(eligible("PENDING_HR_APPROVAL"), false);
  assert.equal(eligible("APPROVED", "2026-12-15"), false);
  assert.equal(eligible("APPROVED", today, ["LOCKED"]), false);
  assert.equal(eligible("APPROVED", today, [], 1), false);
});
