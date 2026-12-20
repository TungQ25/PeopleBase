import { lockReady } from "./model.ts";

const readinessCodes: Record<string, string> = {
  MISSING_FINALIZED_ATTENDANCE: "Thiếu công đã chốt",
  DUPLICATE_FINALIZED_ATTENDANCE: "Trùng nguồn công đã chốt",
  MISSING_PLAN_ASSIGNMENT: "Thiếu phân bổ kế hoạch",
  MISSING_EMPLOYMENT_CONTEXT: "Thiếu thông tin hiệu lực làm việc",
  MISSING_PRIMARY_CONTRACT: "Thiếu hợp đồng chính",
  NO_CONFIRMED_EMPLOYEE_DAYS: "Chưa có ngày nhân viên được xác nhận cho kỳ",
  PERIOD_NOT_OPEN: "Kỳ lương chưa ở trạng thái Đang mở",
  SEALED_SNAPSHOT: "Kỳ đang giữ bản chụp đã niêm phong",
  UNVERIFIED_SNAPSHOT_HISTORY: "Lịch sử bản chụp chưa xác minh",
  PAYROLL_RUN_EXISTS: "Kỳ đã có lần tính lương",
  UNVERIFIED_ADJUSTMENT: "Chưa xác minh được nguồn điều chỉnh",
  BLOCKING_PAYROLL_ISSUE: "Có vấn đề lương đang chặn kỳ",
  PAYROLL_CALCULATION_BLOCKING: "Có vấn đề chặn tính lương",
  ASSIGNMENT_MISSING: "Thiếu lịch",
  MISSING_OR_OVERLAP_SALARY: "Thiếu hoặc trùng mức lương",
  INVALID_ALLOWANCE_SOURCE: "Nguồn phụ cấp không hợp lệ",
  MISSING_DEDUCTIONS: "Thiếu bảo hiểm và thuế",
  UNCONFIRMED_DEDUCTIONS: "Khấu trừ chưa xác nhận",
  INVALID_DEDUCTION_SOURCE: "Nguồn khấu trừ không hợp lệ",
  INVALID_WORK_CREDIT_POLICY: "Chưa xác minh được chính sách quy đổi công",
  INVALID_OT_BASIS_POLICY: "Chưa xác minh được căn cứ tăng ca",
  LEAVE_CONFLICT_OR_HISTORY: "Lịch sử nghỉ phép thiếu hoặc có xung đột",
  WORK_CREDIT: "Quy đổi công",
  WORK_CREDIT_DECISION_REQUIRED: "Cần quyết định số phút hưởng lương",
};
export const readinessReasons = (items: string[]) =>
  items.map((x) => readinessCodes[x] ?? x).join(" · ");

type Block = { blockers: string[] };
type Summary = Block & { employeeId: number; ready: number; blocked: number; excluded?: number };

export type Ready = Block & {
  periodId: number;
  scope: string;
  employeeCount: number;
  coveredDays: number;
  requiredDays: number;
  attendanceComplete: boolean;
  compensationCoveredDays: number;
  compensationComplete: boolean;
  inputRequiredEmployees: number;
  inputCoveredEmployees: number;
  inputComplete: boolean;
  checkedSourcesReady: boolean;
  inputLockReady: boolean;
  holds: string[];
  days: (Block & {
    employeeId: number;
    workDate: string;
    attendancePeriodId: number | null;
    finalizedVersionId: number | null;
    finalizedVersionNo: number | null;
  })[];
  workCreditComplete: boolean;
  workCreditPreviews: (Block & {
    employeeId: number;
    standardMinutes: number | null;
    payableMinutes: number | null;
  })[];
  overtimeComplete: boolean;
  overtimeSummaries: Summary[];
  kpiBonusComplete: boolean;
  kpiBonusSummaries: Summary[];
};

type SourceStatus = "ready" | "blocked" | "unchecked" | "none";

export function readinessChecklist(id: number, r: Ready) {
  if (id !== r.periodId || r.scope !== "ORGANIZATION") return null;
  const blockers = [...new Set([...r.blockers,
    ...r.overtimeSummaries.flatMap((item) => item.blockers),
    ...r.kpiBonusSummaries.flatMap((item) => item.blockers)])];
  const has = (...codes: string[]) => codes.some((code) => blockers.includes(code));
  const byDay = (covered: number) =>
    r.requiredDays > 0 ? `${covered}/${r.requiredDays} ngày nhân viên` : "Chưa có ngày cần đối soát";
  const earningStatus = (complete: boolean, items: Summary[]): SourceStatus =>
    !complete ? "blocked" : items.some((item) => item.ready > 0) ? "ready" : "none";
  const sources: { name: string; check: string; status: SourceStatus; detail?: string }[] = [
    { name: "Nhân sự / Hợp đồng", check: "Ngày nhận việc, ngày làm cuối và hợp đồng chính có hiệu lực",
      status: has("MISSING_EMPLOYMENT_CONTEXT", "MISSING_PRIMARY_CONTRACT", "CONTRACT_PENDING_EFFECTIVE",
        "MISSING_PLAN_ASSIGNMENT", "INACTIVE_POLICY_REVIEW", "REHIRE_REVIEW") ? "blocked" :
        r.compensationComplete ? "ready" : "unchecked" },
    { name: "Lương và phụ cấp", check: "Mức hưởng theo ngày và phân bổ có hiệu lực",
      status: r.compensationComplete ? "ready" : "blocked", detail: byDay(r.compensationCoveredDays) },
    { name: "Lịch làm việc / Ngày nghỉ", check: "Lịch và ngày nghỉ bao phủ kỳ khi quy đổi công",
      status: has("ASSIGNMENT_MISSING", "ATTENDANCE_SCHEDULE_MISMATCH", "SCHEDULE_GAP_OR_CHANGED")
        ? "blocked" : r.workCreditComplete ? "ready" : "unchecked" },
    { name: "Chấm công", check: "Kỳ công và phiên đã chốt theo từng ngày làm việc",
      status: r.attendanceComplete ? "ready" : "blocked", detail: byDay(r.coveredDays) },
    { name: "Nghỉ phép", check: "Khoảng nghỉ được duyệt và lịch sử nguồn khi quy đổi công",
      status: has("LEAVE_CONFLICT_OR_HISTORY", "COMPENSATORY_LEDGER_MISSING", "LEAVE_POLICY_REQUIRED")
        ? "blocked" : r.workCreditComplete ? "ready" : "unchecked" },
    { name: "Tăng ca", check: "Thực tế đã xác nhận, đủ điều kiện đưa vào lương",
      status: earningStatus(r.overtimeComplete, r.overtimeSummaries),
      detail: r.overtimeSummaries.length > 0
        ? `${r.overtimeSummaries.reduce((sum, item) => sum + (item.excluded ?? 0), 0)} nguồn loại khỏi lương`
        : undefined },
    { name: "Thuế TNCN / BH người lao động", check: "Đầu vào theo nhân viên đã xác nhận, kể cả số 0",
      status: r.inputComplete ? "ready" : has("MISSING_DEDUCTIONS", "UNCONFIRMED_DEDUCTIONS", "INVALID_DEDUCTION_SOURCE")
        ? "blocked" : "unchecked",
      detail: r.inputRequiredEmployees > 0
        ? `${r.inputCoveredEmployees}/${r.inputRequiredEmployees} nhân viên đủ đầu vào chung` : undefined },
    { name: "Thưởng KPI", check: "Nguồn đã duyệt, đúng phiên và mốc khóa lần đầu",
      status: earningStatus(r.kpiBonusComplete, r.kpiBonusSummaries) },
    { name: "Điều chỉnh", check: "Tham chiếu và phiên điều chỉnh đã duyệt",
      status: has("UNVERIFIED_ADJUSTMENT") ? "blocked" : "unchecked" },
  ];
  return {
    blockers,
    sources,
    readyCount: sources.filter((source) => source.status === "ready").length,
    readyToLock: lockReady(r) && blockers.length === 0,
  };
}
