export type AccountStatus = "PENDING_ACTIVATION" | "ACTIVE" | "LOCKED" | "DISABLED";
export type EmployeeStatus = "PENDING_ONBOARDING" | "ACTIVE" | "TEMPORARILY_INACTIVE" | "RESIGNED";
export type Gender = "MALE" | "FEMALE" | "OTHER";

export interface Account {
  accountId: number;
  username: string;
  accountType: "SYSTEM_OWNER" | "MEMBER";
  roles: string[];
  managementLevel: ManagementLevel | null;
  grants: EffectiveGrant[];
  status: AccountStatus;
  employeeId: number | null;
  employeeCode: string | null;
  fullName: string | null;
  lastLoginAt: string | null;
  lifecycleActions: AccountLifecycleAction[];
  canResendActivation: boolean;
  canResetPassword: boolean;
  navigationContext?: NavigationContext | null;
  version: number;
}

export interface NavigationContext {
  linkedEmployee: boolean;
  personalWorkflowsSupported: boolean;
}

export interface LoginResponse {
  accessToken: string;
  tokenType: string;
  expiresAt: string;
  account: Account;
}

export interface AccountDirectoryQuery {
  search?: string;
  accountType?: Account["accountType"] | "";
  status?: AccountStatus | "";
  managementLevel?: ManagementLevel | "";
  role?: string;
  departmentId?: string;
  page: number;
  size: number;
}

export interface AccountDirectory extends PageResult<Account> {
  summary: { total: number; active: number; pendingActivation: number; locked: number; disabled: number };
  filters: { roles: string[]; departments: { id: number; name: string }[] };
}

export interface AccountDetail {
  account: Account;
  employee: {
    employeeId: number; employeeCode: string; fullName: string; employeeStatus: EmployeeStatus;
    workEmail: string; department: { id: number; name: string } | null; managementLevel: ManagementLevel | null;
  } | null;
  effectivePermissions: EffectiveGrant[] | null;
  canViewEmployee: boolean;
}

export interface Department {
  id: number;
  code: string;
  name: string;
  description: string | null;
  active: boolean;
  hrDepartment: boolean;
  canCreateEmployee: boolean;
  canUpdate: boolean;
  revision: string;
  createdAt: string;
  updatedAt: string;
}

export interface Position {
  id: number;
  code: string;
  name: string;
  description: string | null;
  responsibilities: string | null;
  active: boolean;
  revision: string;
  createdAt: string;
  updatedAt: string;
}

export interface OrganizationManager { state: "ASSIGNED" | "UNASSIGNED" | "NOT_AUTHORIZED"; employeeId: number | null; name: string | null }
export interface OrganizationEmployee { id: number; code: string; name: string; position: string; managementLevel: string; status: string }
export interface OrganizationTeam { id: number; code: string; name: string; description: string | null; active: boolean; departmentId: number; version: number; manager: OrganizationManager; employeeCount: number | null; revision: string; canUpdate: boolean }
export interface OrganizationDepartmentEntry { department: Department; manager: OrganizationManager; employeeCount: number | null; teamCount: number }
export interface OrganizationDepartmentDetail { department: Department; asOf: string; manager: OrganizationManager; employeeCount: number | null; teams: OrganizationTeam[]; employees: OrganizationEmployee[]; canCreateTeam: boolean }
export interface OrganizationDeactivationCheck {kind: "DEPARTMENT" | "TEAM" | "POSITION"; id: number; name: string; active: boolean; revision: string; activeTeams: number; currentEmployees: number; futureEmployees: number; currentManagers: number; futureManagers: number; approvedChanges: number; allowed: boolean}
export interface OrganizationTeamDetail { team: OrganizationTeam; asOf: string; employees: OrganizationEmployee[] }

export type ManagementLevel = "EMPLOYEE" | "TEAM_MANAGER" | "DEPARTMENT_MANAGER" | "CEO";
export type ReportingProfile = "HR_SPECIALIST";
export type EmployeeAction = "EDIT_PROFILE" | "CONFIRM_JOIN" | "CANCEL_ONBOARDING" | "PROVISION_ACCOUNT" | "RESEND_ACTIVATION";

interface EmployeePersonal {
  firstName: string;
  lastName: string;
  dateOfBirth: string;
  gender: Gender;
  phone: string;
  personalEmail: string;
  address: string;
}

interface ReportingManager {
  id: number;
  employeeCode: string;
  fullName: string;
}

export interface EmployeeDirectory extends PageResult<Pick<Employee,
  "id" | "employeeCode" | "fullName" | "companyEmail" | "departmentName" | "teamId" | "teamName" | "positionName" |
  "managementLevel" | "employeeTypeCode" | "employeeTypeName" | "status"> & { canEdit: boolean }> {
  counts: Partial<Record<EmployeeStatus, number>>;
  units: { departmentId: number; departmentName: string; teamId: number | null; teamName: string | null }[];
  types: { code: string; name: string }[];
  levels: ManagementLevel[];
}

export interface Employee extends EmployeePersonal {
  businessDate: string;
  profileVisible: boolean;
  accountVisible: boolean;
  canViewDepartment: boolean;
  canViewTeam: boolean;
  employeeTypeName: string;
  assignmentFrom: string | null;
  assignmentTo: string | null;
  personalEmailEditable: boolean;
  actions: EmployeeAction[];
  id: number;
  employeeCode: string;
  fullName: string;
  companyEmail: string;
  hireDate: string;
  actualJoinDate: string | null;
  terminationDate: string | null;
  onboardingClosedAt: string | null;
  status: EmployeeStatus;
  employeeTypeCode: string;
  avatarAssetId: number | null;
  accountId: number | null;
  accountStatus: AccountStatus | null;
  accountUsername: string | null;
  departmentId: number | null;
  departmentCode: string | null;
  departmentName: string | null;
  teamId: number | null;
  teamName: string | null;
  positionId: number | null;
  positionCode: string | null;
  positionName: string | null;
  managementLevel: ManagementLevel | null;
  reportingProfile: ReportingProfile | null;
  managerId: number | null;
  managerEmployeeCode: string | null;
  managerFullName: string | null;
  m2: ReportingManager | null;
  m3: ReportingManager | null;
  createdAt: string;
  updatedAt: string;
  version: number;
}

export interface EmployeeCreatePayload extends EmployeePersonal {
  cccdNumber: string;
  hireDate: string;
  departmentId: number;
  teamId: number;
  positionId: number;
  employeeTypeCode: string;
  reportingProfile: ReportingProfile | null;
}

export interface EmployeeUpdatePayload extends EmployeePersonal {
  cccdNumber: string | null;
  version: number;
}

export type EmployeeSelfUpdatePayload = Pick<Employee, "phone" | "address" | "avatarAssetId" | "version">;

export interface EmployeeTypeOption {
  code: string;
  name: string;
  autoCreateAccount: boolean;
}

export interface TeamOption {
  canProvision: boolean;
  id: number;
  name: string;
}

export interface EmployeeCreationResponse {
  employee: Employee;
  provisioningWarning: string | null;
}

export interface ApiErrorBody {
  status?: number;
  error?: string;
  message?: string;
  path?: string;
  fieldErrors?: Record<string, string>;
}


export type DataScope = "SELF" | "TEAM" | "DEPARTMENT" | "ORGANIZATION";

export interface EffectiveGrant {
  permission: string;
  scope: DataScope;
  source: string;
}

export interface RoleDefinition {
  id: number;
  code: string;
  name: string;
  description: string | null;
  scope: DataScope;
  active: boolean;
  version: number;
  permissions: string[];
}

export interface AccessCatalog {
  permissions: { code: string; name: string; module: string }[];
  roles: RoleDefinition[];
  levels: { level: ManagementLevel; permission: string; scope: DataScope; mandatory: boolean }[];
}

export interface RoleGrant {
  id: number;
  role: string;
  effectiveFrom: string;
  effectiveTo: string | null;
  reason: string;
  scope: DataScope;
  grantedBy: string;
  revokedBy: string | null;
  hrAppointmentId: number | null;
  roleActive: boolean;
}

export interface RoleGrantOptions {
  canAssign: boolean;
  roles: { id: number; name: string; code: string; scope: DataScope }[];
  revocableGrantIds: number[];
}

export type AccountLifecycleAction = "LOCK" | "UNLOCK" | "DISABLE" | "REVOKE_SESSIONS";
export type ActivationDelivery = "SENT" | "UNSENT" | "NOT_NEEDED";
export interface ActivationOptions { eligible: boolean; destination: string | null; retryAt: string | null; serverTime: string }
export interface PageResult<T> { items: T[]; total: number; page: number; size: number }
