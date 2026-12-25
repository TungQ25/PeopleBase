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
import { readinessChecklist } from "../src/pages/payroll/readiness.ts";
import { defaultRun, sameRunReview } from "../src/pages/payroll/runModel.ts";

test("run overview prioritizes the payroll selection and falls back on a page of history", () => {
  const current = { id: 9, version: 3 };
  const selected = { id: 8, version: 2 };
  const older = { id: 7, version: 1 };
  const period = { selectedRunId: 8, currentRunId: 9 };
  assert.equal(defaultRun({ period, items: [current, selected] }), selected);
  assert.equal(defaultRun({ period, items: [current] }), current);
  assert.equal(defaultRun({ period, items: [older] }), older);
  assert.equal(defaultRun({ period, items: [] }), undefined);
});
test("run review rejects mismatched period, revision, run and pinned source", () => {
  const period = { periodId: 3, status: "CALCULATED", revision: 3, currentRunId: 9, selectedRunId: null };
  const run = { id: 8, version: 2, snapshotId: 4, snapshotVersion: 2, status: "SUPERSEDED" };
  assert.equal(sameRunReview(period, run, { period, run }), true);
  for (const patch of [{ periodId: 2 }, { revision: 4 }, { selectedRunId: 9 }, { status: "IN_REVIEW" }]) {
    assert.equal(sameRunReview(period, run, { period: { ...period, ...patch }, run }), false);
  }
  for (const patch of [{ id: 9 }, { version: 3 }, { snapshotId: 5 }, { snapshotVersion: 1 }]) {
    assert.equal(sameRunReview(period, run, { period, run: { ...run, ...patch } }), false);
  }
});
import { inspectInputTransition, matchesInputReceipt } from "../src/pages/payroll/inputTransitionModel.ts";
import { canReviewWorkDecision, decisionNumber, exactOvertimeSource, sourceMoney } from "../src/pages/payroll/sourceReviewModel.ts";

test("work credit only offers an action on the exact accepted incomplete source", () => {
  const day = { sourceType: "CORRECTED", attendanceVersionId: 8, blockers: ["WORK_CREDIT_DECISION_REQUIRED"] };
  const shift = { presence: "INCOMPLETE", attendanceResultId: 9, acceptedIssueId: 10, lastRevision: 0 };
  assert.equal(canReviewWorkDecision(day, shift), true);
  assert.equal(canReviewWorkDecision({ ...day, blockers: [] }, { ...shift, lastRevision: 2 }), true);
  assert.equal(canReviewWorkDecision({ ...day, sourceType: null }, shift), false);
  assert.equal(canReviewWorkDecision({ ...day, blockers: ["ATTENDANCE_SCHEDULE_MISMATCH"] }, shift), false);
  assert.equal(canReviewWorkDecision(day, { ...shift, acceptedIssueId: null }), false);
  assert.equal(canReviewWorkDecision(day, { ...shift, presence: "ATTENDED" }), false);
  assert.equal(decisionNumber("0", 0, 240), 0);
  for (const value of ["", "-1", "241", "0.5", "1e2"]) {
    assert.throws(() => decisionNumber(value, 0, 240));
  }
});

test("earning review pairs only the exact OT confirmation and preserves missing, zero and approved decimals", () => {
  const source = { detailId: 1, requestId: 3, version: 2 };
  const preview = { detailId: 1, requestId: 3, confirmationVersion: 2 };
  assert.equal(exactOvertimeSource(source, preview), true);
  assert.equal(exactOvertimeSource(source, { ...preview, confirmationVersion: 1 }), false);
  assert.equal(exactOvertimeSource(source, { ...preview, requestId: 4 }), false);
  assert.equal(exactOvertimeSource({ ...source, version: null }, { ...preview, confirmationVersion: null }), false);
  assert.notEqual(sourceMoney(null), sourceMoney(0));
  assert.equal(sourceMoney(123456.5), "123.456,5 ₫");
  assert.equal(sourceMoney("123456789012345678"), "123.456.789.012.345.678 ₫");
});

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

const readiness = {
  periodId: 3, scope: "ORGANIZATION", employeeCount: 1,
  coveredDays: 31, requiredDays: 31, attendanceComplete: true,
  compensationCoveredDays: 31, compensationComplete: true,
  inputCoveredEmployees: 1, inputRequiredEmployees: 1, inputComplete: true,
  workCreditComplete: true, overtimeComplete: true, kpiBonusComplete: true,
  checkedSourcesReady: true, inputLockReady: true,
  blockers: [], holds: ["WORK_CREDIT"], overtimeSummaries: [], kpiBonusSummaries: [],
};
test("readiness uses verified coverage and treats absent optional earnings as no source", () => {
  assert.equal(readinessChecklist(2, readiness), null);
  assert.equal(readinessChecklist(3, { ...readiness, scope: "DEPARTMENT" }), null);
  const check = readinessChecklist(3, readiness);
  assert.equal(check.readyToLock, true);
  assert.equal(check.sources.length, 9);
  assert.equal(check.readyCount, 6);
  assert.equal(check.sources.find((source) => source.name === "Thưởng KPI").status, "none");
  assert.equal(check.sources.find((source) => source.name === "Điều chỉnh").status, "unchecked");
});
test("readiness keeps specific blockers, unknown coverage and actual HOLD visible", () => {
  const check = readinessChecklist(3, {
    ...readiness, requiredDays: 0, coveredDays: 0, attendanceComplete: false,
    compensationCoveredDays: 0, compensationComplete: false, workCreditComplete: false,
    inputCoveredEmployees: 0, inputComplete: false,
    blockers: ["MISSING_DEDUCTIONS"], holds: ["SOURCE_VERIFICATION"],
    kpiBonusComplete: false,
    kpiBonusSummaries: [{ employeeId: 1, blockers: ["LATE_BONUS", "LATE_BONUS"], ready: 0, blocked: 1 }],
  });
  assert.equal(check.readyToLock, false);
  assert.deepEqual(check.blockers, ["MISSING_DEDUCTIONS", "LATE_BONUS"]);
  assert.deepEqual(check.sources.find((source) => source.name === "Chấm công"), {
    name: "Chấm công", check: "Kỳ công và phiên đã chốt theo từng ngày làm việc",
    status: "blocked", detail: "Chưa có ngày cần đối soát",
  });
  assert.equal(check.sources.find((source) => source.name === "Thuế TNCN / BH người lao động").status, "blocked");
});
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
const inputPeriod = { id: 1, status: "OPEN", startDate: "2026-12-01", endDate: "2026-12-31" };
const inputState = { historyComplete: true, reopened: false, blockingRun: false, currentSnapshotUsed: false };
const sealedHistory = {
  ...locked, inputState,
  items: [{ ...item, formatVersion: 2, sealedAt: locked.firstLockedAt, fingerprint: "verified" }],
};

test("lock review distinguishes a first lock, an explicitly reopened period and an unverifiable history", () => {
  const initial = { ...first, inputState };
  assert.equal(inspectInputTransition(inputPeriod, initial).version, 0);
  assert.equal(inspectInputTransition({ ...inputPeriod, endDate: "2026-12-28" }, initial).issue, "INVALID_MONTH");
  assert.equal(inspectInputTransition(inputPeriod, first).issue, "HISTORY_UNKNOWN");
  const openAgain = {
    ...sealedHistory, status: "OPEN", currentSnapshotId: null,
    items: sealedHistory.items.map((row) => ({ ...row, current: false })),
  };
  assert.equal(inspectInputTransition(inputPeriod, openAgain).issue, "HISTORY_UNKNOWN");
  assert.equal(inspectInputTransition(inputPeriod, {
    ...openAgain, inputState: { ...inputState, reopened: true },
  }).version, 3);
});
test("each missing seal field prevents unlocking the current payroll snapshot", () => {
  const period = { ...inputPeriod, status: "INPUT_LOCKED" };
  for (const missing of [{ sealedAt: null }, { fingerprint: "" }, { formatVersion: null }]) {
    const transition = inspectInputTransition(period, {
      ...sealedHistory,
      items: [{ ...sealedHistory.items[0], ...missing }],
    });
    assert.equal(transition.issue, "VERSION_MISMATCH");
    assert.equal(transition.version, null);
    assert.equal(transition.canReviewCalculation, false);
  }
});

test("unlock and the calculation handoff require a sealed manifest, and a used snapshot cannot be reused", () => {
  const period = { ...inputPeriod, status: "INPUT_LOCKED" };
  const fresh = inspectInputTransition(period, sealedHistory);
  assert.equal(fresh.version, 3);
  assert.equal(fresh.canReviewCalculation, true);
  const used = { ...sealedHistory, inputState: { ...inputState, currentSnapshotUsed: true } };
  assert.equal(inspectInputTransition(period, used).version, 3);
  assert.equal(inspectInputTransition(period, used).canReviewCalculation, false);
  const run = { ...used, inputState: { ...used.inputState, blockingRun: true } };
  assert.equal(inspectInputTransition(period, run).issue, "RUN_EXISTS");
  assert.equal(inspectInputTransition(period, run).version, null);
  assert.equal(inspectInputTransition(period, { ...sealedHistory, items: [item] }).version, null);
  assert.equal(inspectInputTransition({ ...period, status: "CALCULATED" }, sealedHistory).canReviewCalculation, false);
});
test("lock and unlock receipts must match the reviewed period, exact version and first cutoff", () => {
  const unlock = { periodId: 1, snapshotId: 17, version: 3, status: "OPEN", firstLockedAt: locked.firstLockedAt };
  assert.equal(matchesInputReceipt(sealedHistory, "unlock", 3, unlock), true);
  assert.equal(matchesInputReceipt(sealedHistory, "unlock", 3, { ...unlock, version: 4 }), false);
  assert.equal(matchesInputReceipt(sealedHistory, "unlock", 3, { ...unlock, snapshotId: 18 }), false);
  const lock = { ...unlock, status: "INPUT_LOCKED", version: 4, snapshotId: 18 };
  assert.equal(matchesInputReceipt(sealedHistory, "lock", 3, lock), true);
  assert.equal(matchesInputReceipt(sealedHistory, "lock", 3, { ...lock, firstLockedAt: "2026-12-19T00:00Z" }), false);
  assert.equal(matchesInputReceipt(sealedHistory, "lock", 3, { ...lock, periodId: 2 }), false);
});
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
