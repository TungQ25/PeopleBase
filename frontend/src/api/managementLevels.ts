import { request } from "./client";
import type { DataScope, ManagementLevel } from "../types";

export interface LevelPermission { permission: string; scope: DataScope; mandatory: boolean; version: number; updatedAt: string; updatedBy: string | null }
export interface LevelPolicy { code: ManagementLevel; allowedScopes: DataScope[]; revision: string; canConfigure: boolean; editablePermissions: string[]; permissions: LevelPermission[]; visibleEmployeeCount: number | null; canViewEmployees: boolean }
export interface PermissionOption { code: string; name: string; module: string; active: boolean }
export interface LevelDirectory { levels: LevelPolicy[]; permissions: PermissionOption[] }
export interface LevelChange { permission: string; scope: DataScope | null }
export interface LevelMember { employeeId: number; employeeCode: string; fullName: string; position: string; department: string | null; team: string | null; canViewAccount: boolean; accountStatus: string | null }
export interface LevelAudit { id: number; occurredAt: string; actor: string; level: ManagementLevel; permission: string; beforeScope: string | null; afterScope: string | null; change: string; reason: string }
export interface LevelPage<T> { items: T[]; total: number; page: number; size: number }
export const managementLevelsApi = {
  directory: () => request<LevelDirectory>("/api/access/levels"),
  members: (level: ManagementLevel, page: number) => request<LevelPage<LevelMember>>(`/api/access/levels/${level}/members?page=${page}&size=10`),
  audit: (filters: Record<string, string | number>) => request<LevelPage<LevelAudit>>(`/api/access/levels/audit?${new URLSearchParams(Object.entries(filters).filter(([,v]) => v !== "").map(([k,v]) => [k,String(v)]))}`),
  configure: (level: ManagementLevel, revision: string, changes: LevelChange[], reason: string) => request<{revision: string}>(`/api/access/levels/${level}/configuration`, {method: "PUT", body: JSON.stringify({revision, changes, reason})}),
};
