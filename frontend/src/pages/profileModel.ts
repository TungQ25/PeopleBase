import { navigationItems, navigationState } from "../routes/navigation.ts";
import { hasGrant } from "../routes/permissions.ts";
import type { Account, Employee, EmployeeSelfUpdatePayload } from "../types";

const destinations = [
  ["my-attendance", "attendance.view"],
  ["my-leave", "leave.view"],
  ["my-contracts", "contract.view"],
  ["my-payslips", "payslip.view_self"],
] as const;

export function profileQuickLinks(account: Account) {
  if (!account.employeeId || account.status !== "ACTIVE") return [];
  return destinations.flatMap(([id, permission]) => {
    const item = navigationItems.find(value => value.id === id);
    return item?.availability === "implemented" && hasGrant(account.grants, permission, ["SELF"])
      && navigationState(account.grants, item, undefined, account.navigationContext, false) === "enabled" ? [item] : [];
  });
}

export function canEditContact(account: Account, employee: Employee) {
  return employee.id === account.employeeId && account.status === "ACTIVE" && !employee.onboardingClosedAt
    && employee.status !== "TEMPORARILY_INACTIVE" && employee.status !== "RESIGNED"
    && hasGrant(account.grants, "employee.update_self", ["SELF"]);
}

export function contactErrors(phone: string, address: string) {
  const errors: Record<string, string> = {};
  if (!phone.trim()) errors.phone = "Nhập số điện thoại cá nhân.";
  else if (phone.trim().length > 20) errors.phone = "Số điện thoại tối đa 20 ký tự.";
  if (!address.trim()) errors.address = "Nhập địa chỉ hiện tại.";
  else if (address.trim().length > 500) errors.address = "Địa chỉ tối đa 500 ký tự.";
  return errors;
}

export function contactPayload(employee: Employee, phone: string, address: string, removeAvatar: boolean): EmployeeSelfUpdatePayload {
  return { phone: phone.trim(), address: address.trim(), avatarAssetId: removeAvatar ? null : employee.avatarAssetId, version: employee.version };
}

export function contactFailure(status: number) {
  if (status === 409) return "conflict";
  if (status === 0 || status === 408 || status >= 500) return "uncertain";
  if (status === 401 || status === 403) return "denied";
  return "rejected";
}
