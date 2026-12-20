export type Header = {
  periodId: number;
  status: string;
  revision: number;
  currentRunId: number | null;
  selectedRunId: number | null;
  snapshotId: number | null;
  snapshotVersion: number | null;
  latestRunVersion: number | null;
};
export type Totals = { gross: number | null; deductions: number | null; net: number | null };
export type Run = Totals & {
  id: number;
  version: number;
  snapshotId: number;
  snapshotVersion: number;
  status: string;
  workflowVersion: number;
  engineVersion: string;
  calculatedById: number;
  calculatedAt: string;
  reviewedById: number | null;
  reviewedAt: string | null;
  approvedById: number | null;
  approvedAt: string | null;
  current: boolean;
  selected: boolean;
  complete: boolean;
};
export type History = {
  period: Header;
  items: Run[];
  nextBeforeVersion: number | null;
};
export type RunReference = Pick<Run, "id" | "version" | "status" | "snapshotId" | "snapshotVersion" | "complete">;

export function canCompareRuns(run: RunReference, previous: RunReference) {
  return run.complete && previous.complete && run.id !== previous.id && previous.version < run.version;
}

export function defaultRun(history: History) {
  const { selectedRunId, currentRunId } = history.period;
  return history.items.find((run) => run.id === selectedRunId)
    ?? history.items.find((run) => run.id === currentRunId)
    ?? history.items[0];
}

export function sameRunReview(header: Header, row: Run, detail: { period: Header; run: Run }) {
  return detail.period.periodId === header.periodId
    && detail.period.status === header.status
    && detail.period.revision === header.revision
    && detail.period.currentRunId === header.currentRunId
    && detail.period.selectedRunId === header.selectedRunId
    && detail.period.snapshotId === header.snapshotId
    && detail.period.snapshotVersion === header.snapshotVersion
    && detail.run.id === row.id
    && detail.run.version === row.version
    && detail.run.snapshotId === row.snapshotId
    && detail.run.snapshotVersion === row.snapshotVersion
    && detail.run.status === row.status;
}
export type Item = {
  employeeId: number;
  component: string;
  direction: string;
  amount: number;
  quantity: number | null;
  rate: number | null;
  multiplier: number | null;
  formula: string;
  sourceKind?: string;
  sourceReferenceId?: number;
  source?: {
    kind: string;
    id: number;
    from: string | null;
    toExclusive: string | null;
  };
};
export type Employee = Totals & {
  employeeId: number;
  reviewIssues?: string[];
  items?: Item[];
};
export type Preview = {
  periodId: number;
  snapshotId: number;
  snapshotVersion: number;
  engineVersion: string;
  currency: string;
  fingerprint: string;
  result: Totals & { employees: Employee[] };
};
export type Receipt = {
  periodId: number;
  status: string;
  revision: number;
  runId: number | null;
  runVersion: number | null;
  snapshotId: number | null;
  snapshotVersion: number | null;
  accepted: boolean;
  blocker: string | null;
};
export type DecisionAction = "review" | "reject" | "approve";
export type DecisionCheck = {
  period: Header;
  run: Run;
  action: "REVIEW" | "REJECT" | "APPROVE";
  fingerprint: string;
  independent: boolean;
  blockingIssueCount: number | null;
};

export function canSubmitDecision(h: Header, r: Run, action: DecisionAction, decision: DecisionCheck) {
  return active(h, r) && sameRunReview(h, r, decision) && decision.action === action.toUpperCase()
    && h.status === (action === "review" ? "CALCULATED" : "IN_REVIEW")
    && /^[a-f0-9]{64}$/.test(decision.fingerprint)
    && (action !== "approve" || (decision.independent && decision.blockingIssueCount === 0));
}

const decisionStatuses: Record<DecisionAction, string> = { review: "IN_REVIEW", reject: "INPUT_LOCKED", approve: "APPROVED" };

export function matchesDecisionReceipt(h: Header, r: Run, action: DecisionAction, receipt: Receipt) {
  return receipt.accepted && receipt.periodId === h.periodId && receipt.status === decisionStatuses[action]
    && receipt.revision > h.revision && receipt.runId === r.id && receipt.runVersion === r.version
    && receipt.snapshotId === r.snapshotId && receipt.snapshotVersion === r.snapshotVersion;
}

export function approvedSelection(h: Header, r: Run) {
  return (h.status === "APPROVED" || h.status === "CLOSED") && r.status === "APPROVED"
    && r.id === h.selectedRunId && r.selected && r.complete && r.workflowVersion === 1
    && r.snapshotId === h.snapshotId && r.snapshotVersion === h.snapshotVersion;
}
export function canExecute(h: Header) {
  return (
    h.status === "INPUT_LOCKED" &&
    h.currentRunId === null &&
    h.selectedRunId === null &&
    !!h.snapshotId &&
    !!h.snapshotVersion
  );
}
export function matches(h: Header, x: Preview) {
  return (
    canExecute(h) &&
    h.periodId === x.periodId &&
    h.snapshotId === x.snapshotId &&
    h.snapshotVersion === x.snapshotVersion
  );
}
export function active(h: Header, r: Run) {
  return (
    h.currentRunId === r.id &&
    r.workflowVersion === 1 &&
    r.complete &&
    r.status === h.status &&
    ["CALCULATED", "IN_REVIEW"].includes(h.status) &&
    h.snapshotId === r.snapshotId &&
    h.snapshotVersion === r.snapshotVersion &&
    !h.selectedRunId
  );
}
