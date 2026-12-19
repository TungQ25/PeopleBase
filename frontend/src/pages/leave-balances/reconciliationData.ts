import type { AssignmentEmployee } from "./assignmentData";

export type ReviewSubject = { employee: AssignmentEmployee; businessDate: string; timezone: string };
export type ReviewDecision = {
  outcome: string;
  yearStart: string;
  basisDate: string;
  recordedAt: string;
  actorId: number;
  reason: string;
  entryNo: number | null;
  availableBefore: number;
  availableAfter: number;
  scheduledDays: number | null;
  qualifyingDays: number | null;
  evidenceAssetId: number | null;
  policyCode: string | null;
  policyRevision: number | null;
};
export type MonthlyReview = {
  subject: ReviewSubject;
  month: string;
  yearStart: string | null;
  basisDate: string | null;
  actualJoinDate: string | null;
  lastWorkingDate: string | null;
  policy: { code: string; revisionNo: number; annualDays: number; monthlyDays: number } | null;
  state: string;
  canRecord: boolean;
  history: ReviewDecision[];
};
export type CarryReview = {
  subject: ReviewSubject;
  targetStart: string;
  sourceStart: string | null;
  sourceEnd: string;
  state: string;
  canRecord: boolean;
  terms: { policyCode: string; revisionNo: number; sourceAvailable: number; cap: number; initialCarry: number } | null;
  reserve: { pending: number; consumed: number; released: number; releasedToTarget: number; correctedToTarget: number } | null;
  history: ReviewDecision[];
};

export const reviewLabels: Record<string, string> = {
  READY: "Đủ bối cảnh để đối soát",
  POSTED: "Đã ghi",
  BELOW_THRESHOLD: "Chưa đạt ngưỡng 50%",
  ISSUE_EMPLOYMENT: "Cần xác minh quan hệ lao động",
  ISSUE_POLICY: "Thiếu chính sách hiệu lực đã xác minh",
  ISSUE_EVIDENCE: "Thiếu minh chứng hợp lệ",
  MONTH_OPEN: "Tháng chưa kết thúc",
  OUTSIDE_EMPLOYMENT: "Ngoài thời gian được xét phép",
  MISSING_BALANCE: "Chưa có quỹ phép cho tháng này",
  YEAR_CLOSED: "Kỳ phép đã chốt",
  MISSING_TARGET: "Chưa khởi tạo kỳ nhận",
  SOURCE_NOT_ENDED: "Kỳ nguồn chưa kết thúc",
  MISSING_SOURCE: "Thiếu kỳ nguồn liền trước",
  SOURCE_ISSUES: "Kỳ nguồn còn vấn đề cần đối soát",
};

export const monthlyUrl = (id: number, month: string) => "/api/leave/employees/" + id + "/annual-accruals/" + month + "-01";
