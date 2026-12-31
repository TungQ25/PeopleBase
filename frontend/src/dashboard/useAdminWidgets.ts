import { useState } from "react";
import { useAuth } from "../context/AuthContext";
import { useData } from "../pages/my-attendance/data";
import { adminDashboardResults, adminDashboardSources, validAccountSummary, validLevels, type AdminSources } from "./adminMetrics";

export function useAdminWidgets() {
  const { account } = useAuth(); const [revision, reload] = useState(0);
  const enabled = adminDashboardSources(account);
  const accounts = useData<NonNullable<AdminSources["accounts"]>>(enabled.accounts ? "/api/accounts?page=0&size=1" : null, revision);
  const roles = useData<NonNullable<AdminSources["roles"]>>(enabled.roles ? "/api/access/roles?page=0&size=1" : null, revision);
  const levels = useData<NonNullable<AdminSources["levels"]>>(enabled.roles ? "/api/access/levels" : null, revision);
  const sources = [[enabled.accounts, accounts], [enabled.roles, roles], [enabled.roles, levels]] as const;
  const invalid = enabled.accounts && accounts.data && !validAccountSummary(accounts.data.summary)
    || enabled.roles && levels.data && !validLevels(levels.data)
    || enabled.roles && roles.data && (!Number.isSafeInteger(roles.data.summary?.active) || roles.data.summary.active < 0);
  return { results: adminDashboardResults(account, { accounts: accounts.data, roles: roles.data, levels: levels.data }),
    loading: sources.some(([on, source]) => on && !source.data && !source.failed),
    failed: Boolean(invalid || sources.some(([on, source]) => on && source.failed)), retry: () => reload(value => value + 1) };
}
