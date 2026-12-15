import { vi } from "./vi.ts";

const steps: Record<string, string> = {
  MINOR_HR: "Chuyên viên nhân sự hoặc Trưởng phòng Nhân sự",
  MAJOR_HR: "Trưởng phòng Nhân sự",
  MAJOR_CEO: "Tổng giám đốc",
  CEO_ESCALATION: "Tổng giám đốc (thay bước nhân sự)",
};
export const approvalStep = (code: string) => steps[code] ?? code;

export const levels = {
  EMPLOYEE: vi.people.employees,
  TEAM_MANAGER: vi.access.teamManager,
  DEPARTMENT_MANAGER: vi.access.departmentManager,
  CEO: "CEO",
} as const;

const roles = new Map([
  ["HR_SPECIALIST", ["HR Specialist", vi.people.hrSpecialist]],
  ["HR_MANAGER", ["HR Manager", "Trưởng bộ phận nhân sự"]],
  ["CB_SPECIALIST", ["C&B Specialist", "Chuyên viên C&B"]],
  ["FINANCE", ["Finance", "Tài chính"]],
]);

// Never translate arbitrary role names, including renamed built-in roles.
export function roleLabel(code: string, name?: string) {
  const entry = roles.get(code);
  return entry && (name === undefined || name === entry[0]) ? entry[1] : name ?? code;
}

const labels = new Map<string, string>(Object.entries({
  ...levels,
  ACTIVE: vi.common.active, INACTIVE: vi.common.inactive,
  PENDING_ACTIVATION: vi.access.pendingActivation, LOCKED: vi.access.locked, DISABLED: vi.access.disabled,
  SYSTEM_OWNER: vi.access.systemOwner, MEMBER: vi.access.member,
  SELF: "Bản thân", TEAM: vi.people.teams, DEPARTMENT: vi.people.departments, ORGANIZATION: "Toàn tổ chức",
  PENDING_ONBOARDING: "Chờ tiếp nhận", TEMPORARILY_INACTIVE: "Tạm ngừng làm việc", RESIGNED: "Đã nghỉ việc",
  MALE: "Nam", FEMALE: "Nữ", OTHER: "Khác",
  REGULAR: "Nhân viên chính thức", PROBATION: "Nhân viên thử việc", INTERN: "Thực tập sinh",
  PART_TIME: "Nhân viên bán thời gian", CONTRACTOR: "Nhân sự hợp đồng",
  GRANT: vi.access.grant, REVOKE: vi.access.revoke, SCOPE_CHANGE: vi.access.scopeChange, UNCHANGED: "Không đổi",
  ROLE_CREATED: vi.access.createRole, ROLE_CONFIGURED: "Cấu hình vai trò",
}));

export function displayCode(code: string) {
  return labels.get(code) ?? roleLabel(code);
}

const modules = new Map<string, string>(Object.entries({
  ACCOUNT: vi.access.accounts, MANAGEMENT_LEVEL: vi.people.managementLevel,
  EMPLOYEE: vi.people.employees, ORGANIZATION: vi.people.organization,
  DEPARTMENT: vi.people.departments, POSITION: vi.people.positions, TEAM: vi.people.teams,
  ROLE: vi.access.rolesAndPermissions, WORKFLOW: "Quy trình", LIFECYCLE: vi.navigation.personnelChanges,
  ATTENDANCE: vi.navigation.attendance, LEAVE: vi.navigation.leaveManagement,
  OVERTIME: vi.navigation.overtimeManagement, KPI: vi.navigation.kpiManagement,
  PAYROLL: vi.navigation.payroll, PAYSLIP: "Phiếu lương", CONTRACT: vi.navigation.contracts,
  AUTH: "Xác thực", ACCESS: "Quản lý truy cập", SCHEDULE: vi.navigation.workSchedule,
}));

export function moduleLabel(code: string) {
  return modules.get(code.toUpperCase()) ?? code;
}

const auditFields = new Map(Object.entries({
  name: vi.access.roleName, code: vi.access.roleCode, description: vi.common.description,
  scope: vi.access.defaultScope, defaultScope: vi.access.defaultScope, version: "Phiên bản",
  active: vi.common.status, permissions: vi.access.permissions,
}));
export function auditField(key: string) {
  return auditFields.get(key) ?? key;
}
export function auditValue(key: string, value?: string) {
  if (value == null) return "—";
  if (key === "scope" || key === "defaultScope") return displayCode(value);
  if (key === "active" && (value === "true" || value === "false")) return value === "true" ? vi.common.active : vi.common.inactive;
  return value;
}
