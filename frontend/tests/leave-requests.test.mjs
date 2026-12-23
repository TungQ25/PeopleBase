import test from "node:test";
import assert from "node:assert/strict";
import { canCorrect } from "../src/pages/leave-requests/rules.ts";
import { postLoginPath } from "../src/routes/navigation.ts";

test("approval queue needs both non-self leave visibility and a decision permission", () => {
  const path = "/leave-approvals";
  const view = { permission: "leave.view", scope: "ORGANIZATION" };
  assert.equal(postLoginPath(path, [view]), "/dashboard");
  for (const action of ["approve_manager", "approve_hr", "reject", "cancel_approve"]) {
    const grant = { permission: "leave." + action, scope: "TEAM" };
    assert.equal(postLoginPath(path, [{ ...view, scope: "SELF" }, grant]), "/dashboard");
    assert.equal(postLoginPath(path, [view, { ...grant, scope: "SELF" }]), "/dashboard");
    assert.equal(postLoginPath(path, [view, grant]), path);
  }
});

test("correction becomes available on the leave date only after approval", () => {
  const day = "2028-02-29";
  assert.equal(canCorrect("APPROVED", day, day, [], 0), true);
  for (const status of ["DRAFT", "PENDING_MANAGER_APPROVAL", "REJECTED", "CANCELLED"]) {
    assert.equal(canCorrect(status, day, day, [], 0), false);
  }
});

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
