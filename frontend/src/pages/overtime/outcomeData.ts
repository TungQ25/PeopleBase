export const outcomesUrl = "/api/overtime/management/outcomes";

export const outcomeStatuses: Record<string,string> = {
  PENDING:"Chờ xác nhận", BLOCKED:"Cần xử lý nguồn", ZERO:"Đã xác nhận 0 giờ",
  PAID_READY:"Chờ chuẩn bị nguồn lương", PAID_PREPARED:"Đã chuẩn bị nguồn lương",
  PAID_REVERSED:"Đã đảo nguồn lương", LEAVE_REVIEW:"Đối chiếu sổ nghỉ bù",
};

export type OutcomeRow = {
  detailId: number; requestId: number; requestCode: string;
  employee: { id: number; name: string | null; code: string | null };
  workDate: string; type: string; confirmationId: number | null; version: number | null;
  confirmedSeconds: number | null; status: string;
};

export type PayrollLink = {
  periodId: number; code: string; periodState: string; referenceId: number | null; claimed: boolean;
  sourceSeconds: number | null; currentSeconds: number | null; deltaSeconds: number | null;
  grantId: number | null; reversalId: number | null; sourceAction: "POST_PAID" | "REVERSE_PAID" | null;
};

export type Outcome = {
  row: OutcomeRow;
  approval: { start: string; end: string; originalType: string; decisionId: number; policyRevision: number };
  versions: {
    id: number; version: number; type: string; seconds: number; actorId: number; at: string; reason: string;
    reopenedAt: string | null; reopenReason: string | null; adjustedEvidence: boolean;
  }[];
  payroll: PayrollLink[];
  leave: {
    confirmationId: number; netSeconds: string; expectedSeconds: string; deltaSeconds: string;
    canCredit: boolean; canReconcile: boolean;
  } | null;
  sourceHistory: {
    module: "PAYROLL" | "LEAVE"; id: number; relatedId: number | null; confirmationId: number;
    operation: string; amountSeconds: string; actorId: number; at: string; reason: string;
  }[];
  correctionConfirmationIds: number[];
  correctionTarget: string | null;
};

export function routeId(value: string | null) {
  if (!value || !/^\d+$/.test(value)) return undefined;
  const id = Number(value);
  return Number.isSafeInteger(id) && id > 0 ? id : undefined;
}

export function exactDuration(value: string | null, signed = false) {
  if (value == null) return "—";
  const negative = value.startsWith("-");
  const [whole,fraction = ""] = value.replace(/^-/,"").split(".");
  const seconds = BigInt(whole);
  const sign = negative ? "−" : signed && (seconds || /[1-9]/.test(fraction)) ? "+" : "";
  const minutes = seconds / 60n;
  const remainder = seconds % 60n;
  return sign + (minutes ? minutes + " phút" : "") +
    (remainder || fraction ? `${minutes ? " " : ""}${remainder}${fraction ? "," + fraction : ""} giây` : minutes ? "" : "0 phút");
}
