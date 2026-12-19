import test from "node:test";
import assert from "node:assert/strict";
import {
  checkMonth,
  calendarMonth,
  policyCoversMonth,
  expectedVersion,
  lockReady,
  money,
} from "../src/pages/payroll/model.ts";
import { postLoginPath } from "../src/routes/navigation.ts";

test("period requires organization visibility", () => {
  for (const scope of ["TEAM", "SELF", "DEPARTMENT", "ORGANIZATION"]) {
    assert.equal(
      postLoginPath(
        "/payroll",
        [{ permission: "payroll.view", scope }],
        null,
        false,
      ),
      scope === "ORGANIZATION" ? "/payroll" : "/dashboard",
    );
  }
});
test("period checks leap day and exclusive policy end", () => {
  const policy = { effectiveFrom: "2028-02-01", effectiveTo: "2028-03-01" };
  checkMonth("2028-02", "2028-02-29", policy);
  assert.throws(() => checkMonth("2028-02", "2028-02-28", policy));
  assert.throws(() =>
    checkMonth("2028-02", "2028-03-01", {
      ...policy,
      effectiveTo: "2028-02-29",
    }),
  );
  assert.throws(() =>
    checkMonth("2028-02", "2028-03-01", {
      ...policy,
      effectiveFrom: "2028-02-02",
    }),
  );
});
test("creation only offers policies that cover the full selected calendar month", () => {
  assert.equal(calendarMonth(""), null);
  assert.equal(calendarMonth("2028-13"), null);
  assert.equal(calendarMonth("0000-01"), null);
  const month = calendarMonth("2028-02");
  assert.deepEqual(month, { start: "2028-02-01", end: "2028-02-29" });
  assert.equal(policyCoversMonth({ effectiveFrom: "2028-02-01", effectiveTo: "2028-03-01" }, month), true);
  assert.equal(policyCoversMonth({ effectiveFrom: "2028-02-01", effectiveTo: "2028-02-29" }, month), false);
  assert.equal(policyCoversMonth({ effectiveFrom: "2028-02-02", effectiveTo: null }, month), false);
});
test("missing amounts are not zero", () =>
  assert.notEqual(money(null), money(0)));
const first = {
  periodId: 1,
  status: "OPEN",
  latestVersion: null,
  historyUnknown: false,
  firstLockedAt: null,
  currentSnapshotId: null,
  items: [],
};
const item = { snapshotId: 17, version: 3, current: true, sealed: true };
const locked = {
  ...first,
  status: "INPUT_LOCKED",
  latestVersion: 3,
  firstLockedAt: "2026-12-14T00:00Z",
  currentSnapshotId: 17,
  items: [item],
};
test("initial lock, unlock and relock preserve version", () => {
  assert.equal(expectedVersion(1, "OPEN", first), 0);
  assert.equal(expectedVersion(1, "INPUT_LOCKED", locked), 3);
  assert.equal(
    expectedVersion(1, "OPEN", {
      ...locked,
      status: "OPEN",
      currentSnapshotId: null,
      items: [{ ...item, current: false }],
    }),
    3,
  );
});
test("inconsistent, unknown and unsealed history fails closed", () => {
  for (const bad of [
    { historyUnknown: true },
    { periodId: 9 },
    { status: "OPEN" },
    { currentSnapshotId: 12 },
    { latestVersion: 1 },
    { items: [{ ...item, sealed: false }] },
  ]) {
    assert.equal(
      expectedVersion(1, "INPUT_LOCKED", { ...locked, ...bad }),
      null,
    );
  }
});
test("every required source and server decision must allow locking", () => {
  const ready = {
    inputLockReady: true,
    checkedSourcesReady: true,
    attendanceComplete: true,
    compensationComplete: true,
    inputComplete: true,
    workCreditComplete: true,
    overtimeComplete: true,
    kpiBonusComplete: true,
    blockers: [],
    holds: [],
  };
  assert.ok(lockReady(ready));
  for (const k of Object.keys(ready).filter((k) => ready[k] === true))
    assert.equal(lockReady({ ...ready, [k]: false }), false);
  assert.equal(
    lockReady({ ...ready, blockers: ["MISSING_DEDUCTIONS"] }),
    false,
  );
  assert.equal(lockReady({ ...ready, holds: ["UNKNOWN"] }), false);
});
