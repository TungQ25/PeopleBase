package com.peoplebase.api.payroll.dto;

import java.time.LocalDate;
import java.util.List;

public record PayrollReadiness(long periodId, String scope, int employeeCount, int requiredDays, int coveredDays,
                               boolean attendanceComplete, int compensationCoveredDays, boolean compensationComplete,
                               int inputRequiredEmployees, int inputCoveredEmployees, boolean inputComplete,
                               boolean checkedSourcesReady, boolean inputLockReady,
                               List<String> blockers, List<String> holds, List<Day> days) {
    public record Day(long employeeId, LocalDate workDate, Long attendancePeriodId, Long finalizedVersionId,
                      Integer finalizedVersionNo, List<String> blockers) {}
}
