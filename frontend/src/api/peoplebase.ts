import { request } from "./client.ts";
import type {
  Account,
  AccountDetail,
  AccountDirectory,
  AccountDirectoryQuery,
  AccountLifecycleAction,
  ActivationDelivery,
  AccessCatalog,
  DataScope,
  ManagementLevel,
  EmployeeDirectory,
  RoleDefinition,
  RoleGrant,
  RoleGrantOptions,
  Department,
  Employee,
  EmployeeCreationResponse,
  EmployeeCreatePayload,
  EmployeeSelfUpdatePayload,
  EmployeeUpdatePayload,
  EmployeeTypeOption,
  TeamOption,
  EmployeeStatus,
  LoginResponse,
  Position,
} from "../types";

export const authApi = {
  login: (username: string, password: string) =>
    request<LoginResponse>("/api/auth/login", {
      method: "POST",
      body: JSON.stringify({ username, password }),
      accessToken: null,
    }),
  me: (accessToken: string) => request<Account>("/api/auth/me", { accessToken }),
  logout: (accessToken: string) => request<void>("/api/auth/logout", { method: "POST", accessToken }),
  activate: (token: string, password: string) => authPassword("/api/auth/activate", { token, password }, null),
  requestReset: (username: string) => authPassword("/api/auth/password/reset/request", { username }, null),
  resetPassword: (token: string, password: string) => authPassword("/api/auth/password/reset", { token, password }, null),
  changePassword: (accessToken: string, currentPassword: string, password: string) =>
    authPassword("/api/auth/change-password", { currentPassword, password }, accessToken),
};

function authPassword(path: string, payload: object, accessToken: string | null) {
  return request<void>(path, { method: "POST", body: JSON.stringify(payload), accessToken });
}

export const departmentApi = {
  list: (active?: boolean) =>
    request<Department[]>(
      `/api/departments${active === undefined ? "" : `?active=${active}`}`,
    ),
  get: (id: number) => request<Department>(`/api/departments/${id}`),
  create: (payload: Pick<Department, "code" | "name" | "description">) =>
    request<Department>("/api/departments", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  update: (
    id: number,
    payload: Pick<Department, "code" | "name" | "description">,
    revision: string,
  ) =>
    request<Department>(`/api/organization/departments/${id}`, {
      method: "PUT",
      headers: { "If-Match": `"${revision}"` },
      body: JSON.stringify(payload),
    }),
  updateStatus: (id: number, active: boolean) =>
    request<Department>(`/api/departments/${id}/status`, {
      method: "PATCH",
      body: JSON.stringify({ active }),
    }),
};

export const positionApi = {
  list: (active?: boolean) =>
    request<Position[]>(
      `/api/positions${active === undefined ? "" : `?active=${active}`}`,
    ),
  get: (id: number) => request<Position>(`/api/positions/${id}`),
  create: (
    payload: Pick<Position, "code" | "name" | "description" | "responsibilities">,
  ) =>
    request<Position>("/api/positions", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  update: (
    id: number,
    payload: Pick<Position, "code" | "name" | "description" | "responsibilities">,
    revision: string,
  ) =>
    request<Position>(`/api/organization/positions/${id}`, {
      method: "PUT",
      headers: { "If-Match": `"${revision}"` },
      body: JSON.stringify(payload),
    }),
  updateStatus: (id: number, active: boolean) =>
    request<Position>(`/api/positions/${id}/status`, {
      method: "PATCH",
      body: JSON.stringify({ active }),
    }),
};

export const organizationApi = {
  createTeam: (departmentId: number, payload: {code: string; name: string; description: string | null}, revision: string) => request<{id:number;revision:string}>(`/api/organization/departments/${departmentId}/teams`,{method:"POST",headers:{"If-Match":`"${revision}"`},body:JSON.stringify(payload)}),
  updateTeam: (departmentId: number, id: number, payload: {name: string; description: string | null}, revision: string) => request<{id:number;revision:string}>(`/api/organization/departments/${departmentId}/teams/${id}`,{method:"PUT",headers:{"If-Match":`"${revision}"`},body:JSON.stringify(payload)}),
  deactivationCheck: (path: string) => request<import("../types").OrganizationDeactivationCheck>(`/api/organization${path}/deactivation-check`),
  deactivate: (path: string, reason: string, revision: string) => request<{id:number;active:boolean;revision:string}>(`/api/organization${path}/deactivate`,{method:"POST",headers:{"If-Match":`"${revision}"`},body:JSON.stringify({reason,confirmed:true})}),
  departments: () => request<import("../types").OrganizationDepartmentEntry[]>("/api/organization/departments"),
  department: (id: number) => request<import("../types").OrganizationDepartmentDetail>(`/api/organization/departments/${id}`),
  team: (departmentId: number, teamId: number) => request<import("../types").OrganizationTeamDetail>(`/api/organization/departments/${departmentId}/teams/${teamId}`),
};

export const employeeApi = {
  list: (filters?: { departmentId?: number; teamId?: number; status?: EmployeeStatus; employeeTypeCode?: string; managementLevel?: ManagementLevel; search?: string; page?: number }) => {
    const params = new URLSearchParams();
    if (filters?.departmentId)
      params.set("departmentId", String(filters.departmentId));
    if (filters?.teamId) params.set("teamId", String(filters.teamId));
    if (filters?.employeeTypeCode) params.set("employeeTypeCode", filters.employeeTypeCode);
    if (filters?.managementLevel) params.set("managementLevel", filters.managementLevel);
    if (filters?.status) params.set("status", filters.status);
    if (filters?.search) params.set("search", filters.search);
    if (filters?.page) params.set("page", String(filters.page));
    const query = params.toString();
    return request<EmployeeDirectory>(`/api/employees${query ? `?${query}` : ""}`);
  },
  get: (id: number) => request<Employee>(`/api/employees/${id}`),
  me: (signal?: AbortSignal, accessToken?: string) => request<Employee>("/api/employees/me", { signal, accessToken, cache: "no-store" }),
  updateMe: (payload: EmployeeSelfUpdatePayload, signal?: AbortSignal, accessToken?: string) =>
    request<Employee | void>("/api/employees/me", {
      method: "PUT",
      signal, accessToken, cache: "no-store",
      body: JSON.stringify(payload),
    }),
  create: (payload: EmployeeCreatePayload) =>
    request<EmployeeCreationResponse>("/api/employees", {
      method: "POST",
      body: JSON.stringify(payload),
    }),
  update: (id: number, payload: EmployeeUpdatePayload) =>
    request<Employee | undefined>(`/api/employees/${id}`, {
      method: "PUT",
      body: JSON.stringify(payload),
    }),
  types: () => request<EmployeeTypeOption[]>("/api/employees/types"),
  teams: (departmentId: number) =>
    request<TeamOption[]>("/api/employees/teams?departmentId=" + departmentId),
  provision: (id: number) =>
    request<EmployeeCreationResponse>("/api/employees/" + id + "/account", { method: "POST" }),
  confirmJoin: (id: number, payload: { version: number; actualJoinDate: string; reason?: string; evidenceAssetId?: number }) =>
    request<Employee>("/api/employees/" + id + "/confirm-join", { method: "POST", body: JSON.stringify(payload) }),
  cancelOnboarding: (id: number, payload: { version: number; reason: string; evidenceAssetId: number }) =>
    request<Employee>("/api/employees/" + id + "/cancel-onboarding", { method: "POST", body: JSON.stringify(payload) }),
};

export const accountApi = {
  list: () => request<Account[]>("/api/accounts"),
  directory: (query: AccountDirectoryQuery) => {
    const params = new URLSearchParams();
    Object.entries(query).forEach(([key, value]) => { if (value !== undefined && value !== "") params.set(key, String(value)); });
    return request<AccountDirectory>(`/api/accounts?${params}`);
  },
  detail: (id: number) => request<AccountDetail>(`/api/accounts/${id}`),
  lifecycle: (id: number, action: AccountLifecycleAction, reason: string, version: number) =>
    request<Account>(`/api/accounts/${id}/lifecycle/${action}`, { method: "POST", body: JSON.stringify({ reason, version }) }),
  activationOptions: (id: number) => request<import("../types").ActivationOptions>(`/api/accounts/${id}/activation-options`),
  passwordResetOptions: (id: number) => request<import("../types").ActivationOptions>(`/api/accounts/${id}/password-reset-options`),
  resetPassword: (id: number, reason: string) => request<{delivery: ActivationDelivery}>(`/api/accounts/${id}/reset-password`, {method: "POST", body: JSON.stringify({reason})}),
  resend: (id: number, reason?: string) =>
    request<{ delivery: ActivationDelivery }>(`/api/accounts/${id}/resend-activation`, { method: "POST", body: JSON.stringify({ reason }) }),
};

export const accessApi = {
  catalog: () => request<AccessCatalog>("/api/access/catalog"),
  saveRole: (id: number | null, payload: Omit<RoleDefinition, "id" | "version"> & { version?: number; reason: string }) =>
    request<RoleDefinition>(id ? `/api/access/roles/${id}` : "/api/access/roles", {
      method: id ? "PUT" : "POST", body: JSON.stringify(payload),
    }),
  levelPermission: (level: ManagementLevel, permission: string, scope: DataScope | null, reason: string) =>
    request<void>(`/api/access/levels/${level}/permissions/${permission}`, {
      method: "PUT", body: JSON.stringify({ scope, reason }),
    }),
  grants: (id: number) => request<RoleGrant[]>(`/api/access/accounts/${id}/grants`),
  grantOptions: (id: number, effectiveFrom: string, effectiveTo: string) => {
    const params = new URLSearchParams();
    if (effectiveFrom) params.set("effectiveFrom", effectiveFrom);
    if (effectiveTo) params.set("effectiveTo", effectiveTo);
    return request<RoleGrantOptions>(`/api/access/accounts/${id}/grant-options${params.size ? `?${params}` : ""}`);
  },
  grant: (id: number, payload: { roleId: number; reason: string; effectiveFrom?: string; effectiveTo?: string }) =>
    request<RoleGrant>(`/api/access/accounts/${id}/grants`, { method: "POST", body: JSON.stringify(payload) }),
  revoke: (id: number, grantId: number, reason: string) =>
    request<void>(`/api/access/accounts/${id}/grants/${grantId}/revoke`, { method: "POST", body: JSON.stringify({ reason }) }),
};
