import test from "node:test";
import assert from "node:assert/strict";
import { active, canCompareRuns, canExecute, matches } from "../src/pages/payroll/runModel.ts";
import { signed } from "../src/pages/payroll/model.ts";
import { gatesForIssue, issueActions, issueQuery } from "../src/pages/payroll/issueModel.ts";
const h = {
  periodId: 1,
  status: "INPUT_LOCKED",
  currentRunId: null,
  selectedRunId: null,
  snapshotId: 7,
  snapshotVersion: 2,
};
test("preview belongs to locked period and snapshot", () => {
  assert.ok(matches(h, h));
  for (const patch of [
    { periodId: 2 },
    { snapshotId: 8 },
    { snapshotVersion: 3 },
  ])
    assert.equal(matches(h, { ...h, ...patch }), false);
  for (const patch of [
    { status: "OPEN" },
    { selectedRunId: 3 },
    { currentRunId: 3 },
    { snapshotId: null },
  ])
    assert.equal(canExecute({ ...h, ...patch }), false);
});
test("only current complete workflow supports transitions", () => {
  const header = { ...h, status: "CALCULATED", currentRunId: 3 };
  const run = { ...header, id: 3, workflowVersion: 1, complete: true };
  assert.ok(active(header, run));
  for (const patch of [
    { id: 4 },
    { complete: false },
    { workflowVersion: 0 },
    { status: "IN_REVIEW" },
    { snapshotId: 8 },
    { snapshotVersion: 1 },
  ])
    assert.equal(active(header, { ...run, ...patch }), false);
  assert.equal(active({ ...header, selectedRunId: 3 }, run), false);
  assert.equal(
    active({ ...header, status: "APPROVED" }, { ...run, status: "APPROVED" }),
    false,
  );
});
test("signed changes distinguish increase, decrease and no change", () => {
  assert.match(signed(239000), /^\+239\.000/);
  assert.match(signed(-239000), /^-239\.000/);
  assert.match(signed(0), /^0/);
});
test("version comparison requires two distinct auditable runs in version order", () => {
  const previous = { id: 3, version: 1, complete: true };
  const current = { id: 4, version: 2, complete: true };
  assert.ok(canCompareRuns(current, previous));
  assert.equal(canCompareRuns(previous, current), false);
  assert.equal(canCompareRuns(current, { ...previous, id: 4 }), false);
  assert.equal(canCompareRuns(current, { ...previous, complete: false }), false);
  assert.equal(canCompareRuns({ ...current, complete: false }, previous), false);
});

test("payroll issue actions respect activity, decisions and period lifecycle", () => {
  const open = { active: true, state: "OPEN", origin: "SYSTEM", stage: "APPROVAL" };
  const permissions = { resolve: true, review: true, waive: true };
  const warning = { ...open, code: "REVIEW_NOTE", origin: "MANUAL", stage: "WARNING" };
  assert.deepEqual(issueActions(warning, "IN_REVIEW", permissions), { resolve: true, waive: true });
  for (const issue of [
    { ...warning, active: false }, { ...warning, state: "WAIVED" }, { ...warning, origin: "LEGACY" },
    { ...open, code: "NEGATIVE_NET" }, { ...open, code: "SOURCE_STALE" },
  ]) assert.deepEqual(issueActions(issue, "CALCULATED", permissions), { resolve: false, waive: false });
  assert.deepEqual(issueActions(warning, "APPROVED", permissions), { resolve: false, waive: false });
  assert.deepEqual(issueActions({ ...open, code: "ZERO_NET_REVIEW_REQUIRED" }, "IN_REVIEW", { ...permissions, review: false }),
    { resolve: false, waive: false });
  assert.deepEqual(issueActions({ ...open, code: "PAYMENT_REVIEW_REQUIRED" }, "OPEN", permissions),
    { resolve: true, waive: false });
});

test("issue filters pass current gate and cursor to the API", () => {
  assert.equal(issueQuery("", ""), "");
  assert.equal(issueQuery("OPEN", "PAYMENT", 31), "?state=OPEN&gate=PAYMENT&beforeId=31");
  assert.deepEqual(gatesForIssue({ paymentBlocking: true }), ["Chặn chi trả"]);
  assert.deepEqual(gatesForIssue({ approvalBlocking: true, calculationBlocking: true }), ["Chặn tính", "Chặn duyệt"]);
});
