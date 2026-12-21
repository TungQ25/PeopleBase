export type Gate = "CALCULATION" | "APPROVAL" | "PAYMENT";

export type Issue = {
  id: number;
  runId: number | null;
  employeeId: number | null;
  code: string;
  state: string;
  stage: string;
  origin: string;
  active: boolean;
  details: string;
  calculationBlocking: boolean;
  approvalBlocking: boolean;
  paymentBlocking: boolean;
  sourceReferenceId: number | null;
  recordedAt: string;
};

export type IssuePermissions = {
  resolve: boolean;
  review: boolean;
  waive: boolean;
};

export const issueCodes: Record<string, string> = {
  CALCULATION_BLOCKED: "Tính lương bị chặn",
  SOURCE_STALE: "Nguồn đã thay đổi",
  NEGATIVE_NET: "Thực nhận âm",
  ZERO_NET_REVIEW_REQUIRED: "Cần rà soát thực nhận bằng 0",
  NO_ELIGIBLE_APPROVER: "Thiếu người duyệt đủ điều kiện",
  PAYMENT_REVIEW_REQUIRED: "Cần kiểm tra thanh toán",
  REVIEW_NOTE: "Ghi chú rà soát",
};

export const issueStates: Record<string, string> = {
  OPEN: "Đang mở", RESOLVED: "Đã xử lý", WAIVED: "Đã miễn trừ",
};

export const issueGates: Record<Gate, string> = {
  CALCULATION: "Chặn tính", APPROVAL: "Chặn duyệt", PAYMENT: "Chặn chi trả",
};

export function gatesForIssue(issue: Issue) {
  const labels: string[] = [];
  if (issue.calculationBlocking) labels.push(issueGates.CALCULATION);
  if (issue.approvalBlocking) labels.push(issueGates.APPROVAL);
  if (issue.paymentBlocking) labels.push(issueGates.PAYMENT);
  return labels;
}

export function issueActions(issue: Issue, status: string, permissions: IssuePermissions) {
  const open = issue.active && issue.state === "OPEN" && issue.origin !== "LEGACY"
    && status !== "APPROVED" && status !== "CLOSED";
  return {
    resolve: open && permissions.resolve && (
      issue.code === "REVIEW_NOTE" || issue.code === "PAYMENT_REVIEW_REQUIRED"
      || (issue.code === "ZERO_NET_REVIEW_REQUIRED" && permissions.review)
    ),
    waive: open && permissions.waive && issue.code === "REVIEW_NOTE" && issue.stage === "WARNING",
  };
}

export function issueQuery(state: string, gate: string, beforeId?: number) {
  const params = new URLSearchParams();
  if (state) params.set("state", state);
  if (gate) params.set("gate", gate);
  if (beforeId != null) params.set("beforeId", String(beforeId));
  return params.size ? "?" + params : "";
}
