import { calendarMonth, expectedVersion, type Period } from "./model.ts";

const sourceLabels: Record<string, string> = {
  EMPLOYMENT: "Phân công nhân sự",
  CONTRACT: "Hợp đồng",
  COMPENSATION: "Lương và phụ cấp",
  LEAVE: "Nghỉ phép",
  PAID_OT: "Tăng ca trả lương",
  DEDUCTION: "Thuế TNCN / BH người lao động",
  KPI_BONUS: "Thưởng KPI",
  MANUAL: "Khoản nhập theo nguồn duyệt",
};

export const snapshotSourceLabel = (kind: string) => sourceLabels[kind] ?? kind;

export type SnapshotVersion = {
  snapshotId: number;
  version: number;
  current: boolean;
  sealed: boolean;
  preparedAt: string;
  sealedAt: string | null;
  policyId: number;
  workCreditPolicyId: number;
  overtimeBasisPolicyId: number;
  formatVersion: number | null;
  fingerprint: string | null;
  referenceCount: number | null;
  dayCount: number | null;
};

export type SnapshotHistory = {
  periodId: number;
  status: string;
  historyUnknown: boolean;
  latestVersion: number | null;
  currentSnapshotId: number | null;
  firstLockedAt: string | null;
  items: SnapshotVersion[];
  nextBeforeVersion: number | null;
  inputState: {
    historyComplete: boolean;
    reopened: boolean;
    blockingRun: boolean;
    currentSnapshotUsed: boolean;
  };
};

export type InputAction = "lock" | "unlock";

export type InputLockReceipt = {
  periodId: number;
  status: string;
  snapshotId: number;
  version: number;
  firstLockedAt: string;
};

export function inspectInputTransition(period: Pick<Period, "id" | "status" | "startDate" | "endDate">, h: SnapshotHistory) {
  const month = calendarMonth(period.startDate.slice(0, 7));
  const issue =
    h.periodId !== period.id || h.status !== period.status ? "VERSION_MISMATCH"
    : month?.start !== period.startDate || month.end !== period.endDate ? "INVALID_MONTH"
    : h.historyUnknown || h.inputState?.historyComplete !== true ? "HISTORY_UNKNOWN"
    : h.inputState.blockingRun ? "RUN_EXISTS"
    : period.status === "OPEN" && h.latestVersion != null && !h.inputState.reopened ? "HISTORY_UNKNOWN"
    : null;

  const action: InputAction | null = period.status === "OPEN" ? "lock" : period.status === "INPUT_LOCKED" ? "unlock" : null;
  const version = !issue && action ? expectedVersion(period.id, period.status, h) : null;
  const latest = h.items.find((item) => item.version === h.latestVersion);
  // A writer version identifies a sealed manifest, not just the last row in a page.
  const published = version === 0 || (latest?.sealedAt && latest.fingerprint && latest.formatVersion != null);
  const mismatch = action != null && (version == null || !published);
  return {
    action,
    issue: issue ?? (mismatch ? "VERSION_MISMATCH" : null),
    version: mismatch ? null : version,
    latest,
    canReviewCalculation: action === "unlock" && !issue && !mismatch && !h.inputState.currentSnapshotUsed,
  };
}

export function matchesInputReceipt(h: SnapshotHistory, action: InputAction, expected: number, receipt: InputLockReceipt) {
  if (receipt.periodId !== h.periodId || !Number.isSafeInteger(receipt.snapshotId) || receipt.snapshotId < 1
      || !Number.isFinite(Date.parse(receipt.firstLockedAt))
      || h.firstLockedAt != null && receipt.firstLockedAt !== h.firstLockedAt) return false;
  if (action === "unlock") {
    return receipt.status === "OPEN" && receipt.snapshotId === h.currentSnapshotId && receipt.version === expected;
  }
  const last = h.items.find((item) => item.version === h.latestVersion);
  return receipt.status === "INPUT_LOCKED" && receipt.version === expected + 1 && receipt.snapshotId !== last?.snapshotId;
}
