export const url = "/api/payroll/periods";
export const labels: Record<string, string> = {
  OPEN: "Đang mở",
  INPUT_LOCKED: "Đã khóa đầu vào",
  CALCULATED: "Đã tính",
  IN_REVIEW: "Đang rà soát",
  APPROVED: "Đã duyệt",
  CLOSED: "Đã đóng",
};
export type Period = {
  id: number;
  code: string;
  planCode: string;
  policyId: number;
  policyVersionNo: number;
  startDate: string;
  endDate: string;
  payoutTargetDate: string;
  status: string;
  revision: number;
  displayName: string | null;
};
export type Context = {
  period: Period;
  path: string;
  done: (s: string) => void;
};
export function checkMonth(
  month: string,
  payout: string,
  p: { effectiveFrom: string; effectiveTo: string | null },
) {
  const end = new Date(month + "-01T00:00:00Z");
  end.setUTCMonth(end.getUTCMonth() + 1, 0);
  const last = end.toISOString().slice(0, 10);
  if (payout < last)
    throw Error("Ngày trả dự kiến phải từ ngày cuối tháng trở đi.");
  if (
    p.effectiveFrom > month + "-01" ||
    (p.effectiveTo && p.effectiveTo <= last)
  )
    throw Error("Chính sách lương phải bao phủ toàn bộ tháng.");
}
export function money(v: number | null) {
  return v == null
    ? "Chưa có số liệu"
    : Number.isSafeInteger(v)
      ? v.toLocaleString("vi-VN") + " ₫"
      : "Ngoài giới hạn hiển thị chính xác";
}
type LockHistory = {
  periodId: number;
  status: string;
  historyUnknown: boolean;
  latestVersion: number | null;
  currentSnapshotId: number | null;
  firstLockedAt: string | null;
  items: {
    version: number;
    snapshotId: number;
    sealed: boolean;
    current: boolean;
  }[];
};
export function expectedVersion(id: number, status: string, h: LockHistory) {
  if (id !== h.periodId || status !== h.status || h.historyUnknown) return null;
  if (h.latestVersion === null)
    return status === "OPEN" &&
      h.currentSnapshotId === null &&
      h.firstLockedAt === null &&
      !h.items.length
      ? 0
      : null;
  const last = h.items.find((x) => x.version === h.latestVersion);
  if (
    !h.firstLockedAt ||
    !last?.sealed ||
    !Number.isInteger(h.latestVersion) ||
    h.latestVersion < 1
  )
    return null;
  if (status === "OPEN" && h.currentSnapshotId === null && !last.current)
    return last.version;
  if (
    status === "INPUT_LOCKED" &&
    last.current &&
    last.snapshotId === h.currentSnapshotId
  )
    return last.version;
  return null;
}
export function lockReady(r: {
  inputLockReady: boolean;
  checkedSourcesReady: boolean;
  attendanceComplete: boolean;
  compensationComplete: boolean;
  inputComplete: boolean;
  workCreditComplete: boolean;
  overtimeComplete: boolean;
  kpiBonusComplete: boolean;
  blockers: string[];
  holds: string[];
}) {
  return (
    r.inputLockReady &&
    r.checkedSourcesReady &&
    r.attendanceComplete &&
    r.compensationComplete &&
    r.inputComplete &&
    r.workCreditComplete &&
    r.overtimeComplete &&
    r.kpiBonusComplete &&
    !r.blockers.length &&
    r.holds.every((x) => x === "WORK_CREDIT")
  );
}
export function signed(n: number) {
  return (n > 0 ? "+" : "") + money(n);
}
