import type { DataScope, EffectiveGrant } from "../types";

export const organizationScope = ["ORGANIZATION"] as const;
const nonSelfScopes = ["TEAM", "DEPARTMENT", "ORGANIZATION"] as const;

interface RequiredGrant {
  permission: string;
  scopes?: readonly DataScope[];
}

const routePermissions = {
  departments: [
    { permission: "organization.view", scopes: nonSelfScopes },
    { permission: "employee.create", scopes: nonSelfScopes },
    { permission: "employee.view", scopes: nonSelfScopes },
  ],
  positions: [
    { permission: "organization.view", scopes: organizationScope },
    { permission: "employee.create" },
  ],
  access: [{ permission: "role.view", scopes: organizationScope }],
  employees: [{ permission: "employee.view" }],
  addEmployee: [{ permission: "employee.create", scopes: nonSelfScopes }],
  editEmployee: [{ permission: "employee.update" }],
  accounts: [{ permission: "account.view" }],
} satisfies Record<string, readonly RequiredGrant[]>;

export type RouteWithPermission = keyof typeof routePermissions;

export function hasGrant(grants: readonly EffectiveGrant[] | undefined, permission: string, scopes?: readonly DataScope[]) {
  return grants?.some((grant) => grant.permission === permission && (!scopes || scopes.includes(grant.scope))) ?? false;
}

export function canOpenRoute(grants: readonly EffectiveGrant[] | undefined, route: RouteWithPermission) {
  const requirements: readonly RequiredGrant[] = routePermissions[route];
  return requirements.some(({ permission, scopes }) => hasGrant(grants, permission, scopes));
}
