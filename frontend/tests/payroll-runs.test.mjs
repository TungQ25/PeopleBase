import test from "node:test";
import assert from "node:assert/strict";
import { active, canExecute, matches } from "../src/pages/payroll/runModel.ts";
import { signed } from "../src/pages/payroll/model.ts";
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
