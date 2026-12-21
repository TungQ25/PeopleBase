export type AssignmentStatus = "EFFECTIVE" | "SCHEDULED" | "PENDING" | "BLOCKED" | "UNASSIGNED";
export type Assignment = {
  id: number;
  policyId: number;
  effectiveFrom: string;
  effectiveTo: string | null;
  checkStatus: "NOT_REQUIRED" | "PENDING" | "VERIFIED" | "BLOCKED";
  blockingIssue: string | null;
};
export type AssignmentEmployee = { id: number; name: string | null; code: string | null };
export type AssignmentPolicy = { id: number; code: string; name: string; revisionNo: number; effectiveFrom: string };
export type TimelineRow = { assignment: Assignment; policy: AssignmentPolicy; assignedAt: string; reason: string };
export type AssignmentWorkspace = {
  employee: AssignmentEmployee;
  businessDate: string;
  annualLeaveActive: boolean;
  eligibilityIssue: string | null;
  candidates: AssignmentPolicy[];
  timeline: TimelineRow[];
  events: { assignmentId: number; action: string; actorId: number | null; occurredAt: string; reason: string }[];
};
export type AssignmentRoster = {
  items: { employee: AssignmentEmployee; policy: AssignmentPolicy | null; effectiveFrom: string | null; status: AssignmentStatus }[];
  total: number;
  page: number;
  size: number;
  businessDate: string;
  effectiveOn: string;
};
export type AssignmentAction = { mode: "assign" } | { mode: "replace" | "close"; row: TimelineRow };

export const assignmentStatusLabels: Record<AssignmentStatus, string> = {
  EFFECTIVE: "Đang áp dụng",
  SCHEDULED: "Chờ hiệu lực",
  PENDING: "Chờ xác minh",
  BLOCKED: "Bị chặn",
  UNASSIGNED: "Chưa phân công",
};

const issueLabels: Record<string, string> = {
  EMPLOYEE_INELIGIBLE: "Nhân viên chưa đủ điều kiện áp dụng chính sách.",
  CEO_INELIGIBLE: "Đối tượng CEO không thuộc phạm vi áp dụng phép năm V1.",
  LIFECYCLE_CONFLICT: "Cần đối soát hồ sơ vòng đời nhân viên.",
  INVALID_POLICY_TRANSITION: "Cần đối soát phiên bản phân công và trạng thái loại nghỉ.",
};

export const issueLabel = (issue: string) => issueLabels[issue] ?? issue;
export const assignmentUrl = (employee: number) => "/api/leave/employees/" + employee + "/policy-assignments";
export const employeeLabel = ({ id, name, code }: AssignmentEmployee) => name && code ? name + " · " + code : "Nhân viên #" + id;
export const policyLabel = ({ name, code, revisionNo }: AssignmentPolicy) => name + " · " + code + " · Phiên " + revisionNo;

export function isEffective(assignment: Assignment, day: string) {
  return assignment.effectiveFrom <= day && (!assignment.effectiveTo || day < assignment.effectiveTo);
}

export function timelineStatus(assignment: Assignment, day: string) {
  if (assignment.effectiveTo && assignment.effectiveTo <= day) return "Đã kết thúc";
  if (assignment.checkStatus === "PENDING" || assignment.checkStatus === "BLOCKED")
    return assignmentStatusLabels[assignment.checkStatus];
  return assignment.effectiveFrom > day ? assignmentStatusLabels.SCHEDULED : assignmentStatusLabels.EFFECTIVE;
}
