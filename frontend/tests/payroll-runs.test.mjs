import test from "node:test";
import assert from "node:assert/strict";
import { active, approvedSelection, canCompareRuns, canExecute, canSubmitDecision, matches, matchesDecisionReceipt } from "../src/pages/payroll/runModel.ts";
import { signed } from "../src/pages/payroll/model.ts";
import { gatesForIssue, issueActions, issueQuery } from "../src/pages/payroll/issueModel.ts";
import { matchesPublicationReceipt, publicationActions, publicationLabel, samePayslip } from "../src/pages/payroll/payslipManagement.ts";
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

test("review and rejection require the checked revision and a receipt for the same run", () => {
  for (const [action, status, next] of [
    ["review", "CALCULATED", "IN_REVIEW"],
    ["reject", "IN_REVIEW", "INPUT_LOCKED"],
  ]) {
    const header = { ...h, status, currentRunId: 3, revision: 7 };
    const run = { ...header, id: 3, version: 2, workflowVersion: 1, complete: true };
    const check = { period: header, run, action: action.toUpperCase(), fingerprint: "a".repeat(64) };
    assert.ok(canSubmitDecision(header, run, action, check));
    assert.equal(canSubmitDecision({ ...header, revision: 8 }, run, action, check), false);
    const receipt = { ...h, status: next, revision: 8, runId: 3, runVersion: 2, accepted: true };
    assert.ok(matchesDecisionReceipt(header, run, action, receipt));
    for (const change of [{ accepted: false }, { revision: 7 }, { runVersion: 1 }, { snapshotId: 8 }]) {
      assert.equal(matchesDecisionReceipt(header, run, action, { ...receipt, ...change }), false);
    }
  }
});

test("approval requires the checked run, effectual authority and cleared blockers", () => {
  const header = { ...h, status: "IN_REVIEW", currentRunId: 3, revision: 7 };
  const run = { ...header, id: 3, version: 2, workflowVersion: 1, complete: true };
  const check = { period: header, run, action: "APPROVE", fingerprint: "a".repeat(64), independent: true, blockingIssueCount: 0 };
  assert.equal(canSubmitDecision(header, run, "approve", check), true);
  for (const change of [
    { independent: false }, { blockingIssueCount: 1 }, { blockingIssueCount: null },
    { action: "REJECT" }, { fingerprint: "" }, { period: { ...header, revision: 8 } },
    { run: { ...run, snapshotId: 9 } },
  ]) assert.equal(canSubmitDecision(header, run, "approve", { ...check, ...change }), false);
  const receipt = { ...header, accepted: true, status: "APPROVED", revision: 8, runId: 3, runVersion: 2 };
  assert.equal(matchesDecisionReceipt(header, run, "approve", receipt), true);
  assert.equal(matchesDecisionReceipt(header, run, "approve", { ...receipt, snapshotVersion: 3 }), false);
  assert.equal(matchesDecisionReceipt(header, run, "reject", receipt), false);
});

test("handover belongs to the selected approved version and its sealed snapshot", () => {
  const header = { ...h, status: "APPROVED", selectedRunId: 3 };
  const selected = { ...header, id: 3, selected: true, complete: true, workflowVersion: 1 };
  assert.equal(approvedSelection(header, selected), true);
  assert.equal(approvedSelection({ ...header, status: "CLOSED" }, selected), true);
  assert.equal(approvedSelection(header, { ...selected, snapshotId: 8 }), false);
  assert.equal(approvedSelection(header, { ...selected, selected: false }), false);
  assert.equal(approvedSelection(header, { ...selected, status: "SUPERSEDED" }), false);
});

test("managed detail stays bound to the selected payslip, employee and snapshot version", () => {
  const row = { payslipId: 1, employeeId: 2, periodId: 3, runId: 4, runVersion: 5, snapshotVersion: 6,
    runStatus: "APPROVED", selected: true, complete: true };
  assert.ok(samePayslip(row, { ...row }));
  for (const change of [{ employeeId: 1 }, { periodId: 2 }, { runId: 3 }, { runVersion: 4 },
    { snapshotVersion: 5 }, { runStatus: "SUPERSEDED" }, { selected: false }, { complete: false }]) {
    assert.equal(samePayslip(row, { ...row, ...change }), false);
  }
  assert.equal(publicationLabel({ version: row, latestDocument: null }), "Chưa phát hành");
  assert.equal(publicationLabel({ version: row, latestDocument: { operation: "WITHDRAW" } }), "Đã thu hồi");
  assert.equal(publicationLabel({ version: { ...row, runStatus: "CALCULATED" }, latestDocument: null }), "Phiếu nội bộ");
});

test("publication actions require server readiness and the exact approved document state", () => {
  const version = { payslipId: 8, runStatus: "APPROVED", selected: true, complete: true };
  const data = { payslip: { version }, latestDocument: null, publicationReadiness: "READY" };
  const document = { payslipId: 8, revision: 3, operation: "WITHDRAW" };
  assert.deepEqual(publicationActions(data), ["PUBLISH"]);
  assert.deepEqual(publicationActions({ ...data, latestDocument: document }), ["REPUBLISH"]);
  const activeDocument = { ...document, operation: "REPLACE" };
  const active = { ...data, latestDocument: activeDocument, publicationReadiness: "ALREADY_PUBLISHED" };
  assert.deepEqual(publicationActions(active), ["REPLACE", "WITHDRAW"]);
  assert.deepEqual(publicationActions({ ...active, publicationReadiness: "MISSING_PERMISSION" }), []);
  assert.deepEqual(publicationActions({ ...data, latestDocument: activeDocument }), []);
  assert.deepEqual(publicationActions({ ...data, latestDocument: { ...document, payslipId: 9 } }), []);
  assert.deepEqual(publicationActions({ ...data, latestDocument: { ...document, revision: 2147483647 } }), []);
  for (const change of [{ runStatus: "SUPERSEDED" }, { selected: false }, { complete: false }]) {
    assert.deepEqual(publicationActions({ ...data, payslip: { version: { ...version, ...change } } }), []);
  }
});

test("a publication receipt must match target, next document revision and action", () => {
  const version = { periodId: 1, employeeId: 2, runVersion: 3, payslipId: 4 };
  const document = { payslipId: 4, revision: 5, operation: "PUBLISH" };
  const receipt = { periodId: 1, employeeId: 2, runVersion: 3, document };
  assert.ok(matchesPublicationReceipt(receipt, version, "REPUBLISH", 4));
  assert.equal(matchesPublicationReceipt(receipt, version, "WITHDRAW", 4), false);
  for (const change of [{ periodId: 7 }, { employeeId: 7 }, { runVersion: 7 }, { document: null },
    { document: { ...document, payslipId: 7 } }, { document: { ...document, revision: 4 } }]) {
    assert.equal(matchesPublicationReceipt({ ...receipt, ...change }, version, "REPUBLISH", 4), false);
  }
});
