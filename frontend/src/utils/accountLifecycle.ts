import type { AccountLifecycleAction } from "../types";

export const accountOperations: { action: AccountLifecycleAction; permission: string; label: string }[] = [
  { action: "LOCK", permission: "account.lock", label: "Khóa" },
  { action: "UNLOCK", permission: "account.unlock", label: "Mở khóa" },
  { action: "DISABLE", permission: "account.disable", label: "Vô hiệu hóa" },
  { action: "REVOKE_SESSIONS", permission: "account.revoke_sessions", label: "Thu hồi phiên đăng nhập" },
];
