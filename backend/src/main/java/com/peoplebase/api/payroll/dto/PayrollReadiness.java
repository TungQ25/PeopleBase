package com.peoplebase.api.payroll.dto;

import java.time.LocalDate;
import java.util.List;

public record PayrollReadiness(long periodId, String scope, int employeeCount, int requiredDays, int coveredDays,
                               boolean attendanceComplete, int compensationCoveredDays, boolean compensationComplete,
                               int inputRequiredEmployees, int inputCoveredEmployees, boolean inputComplete,
                               boolean checkedSourcesReady, boolean inputLockReady,
                               List<String> blockers, List<String> holds, List<Day> days,
                               boolean workCreditComplete, List<WorkCreditPreview> workCreditPreviews,
                               boolean overtimeComplete, List<OvertimeSummary> overtimeSummaries,
                               boolean kpiBonusComplete, List<KpiBonusSummary> kpiBonusSummaries) {
    public record KpiBonusSummary(long employeeId, int ready, int blocked, List<String> blockers) {}
    public record OvertimeSummary(long employeeId, int ready, int blocked, int excluded, List<String> blockers) {}
    public record WorkCreditPreview(long employeeId, Long workCreditPolicyId, Integer policyVersion,
                                    Integer standardMinutes, Integer payableMinutes, List<String> blockers) {}
    public record Day(long employeeId, LocalDate workDate, Long attendancePeriodId, Long finalizedVersionId,
                      Integer finalizedVersionNo, List<String> blockers) {}
}
