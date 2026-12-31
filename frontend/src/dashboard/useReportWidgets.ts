import { useState } from "react";
import { useAuth } from "../context/AuthContext";
import { useData } from "../pages/my-attendance/data";
import type { ReadReport } from "../pages/reports/peopleReportModel";
import { reportDashboardSources, reportDashboardResults, validPeopleMetrics, validContractMetrics } from "./reportMetrics";

export function useReportWidgets() {
  const { account } = useAuth();const [revision, reload] = useState(0);
  const enabled = reportDashboardSources(account?.grants);
  const people = useData<ReadReport>(enabled.people ? "/api/reports/people/current?page=0&size=1" : null, revision);
  const contracts = useData<ReadReport>(enabled.contracts ? "/api/reports/contracts/current?page=0&size=1" : null, revision);
  const invalid = enabled.people && people.data && !validPeopleMetrics(people.data) || enabled.contracts && contracts.data && !validContractMetrics(contracts.data);
  return { results: reportDashboardResults(account?.grants, { people: people.data, contracts: contracts.data }),
    loading: enabled.people && !people.data && !people.failed || enabled.contracts && !contracts.data && !contracts.failed,
    failed: Boolean(invalid || enabled.people && people.failed || enabled.contracts && contracts.failed), retry: () => reload(v => v + 1) };
}
