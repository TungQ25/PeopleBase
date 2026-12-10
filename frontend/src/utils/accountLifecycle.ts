import type { AccountLifecycleAction } from "../types";

export const accountOperations: { action: AccountLifecycleAction; permission: string; label: string }[] = [
  { action: "LOCK", permission: "account.lock", label: "Lock" },
  { action: "UNLOCK", permission: "account.unlock", label: "Unlock" },
  { action: "DISABLE", permission: "account.disable", label: "Disable" },
  { action: "REVOKE_SESSIONS", permission: "account.revoke_sessions", label: "Revoke sessions" },
];
