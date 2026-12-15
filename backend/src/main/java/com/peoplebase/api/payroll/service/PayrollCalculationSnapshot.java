package com.peoplebase.api.payroll.service;

import com.peoplebase.api.payroll.dto.PayrollInputDtos.Current;
import java.time.LocalDate;
import java.util.List;

/** The persisted V44 payload, never rebuilt from today's employee or input rows. */
public record PayrollCalculationSnapshot(int format, String periodCode, LocalDate start, LocalDate end,
        PayrollEmployeeSnapshotService.Policy policy,
        List<PayrollEmployeeSnapshotService.Day> employees,
        List<PayrollWorkCreditSnapshotService.Employee> work, List<Current> inputs,
        List<PayrollInputSnapshotService.Overtime> overtime,
        List<PayrollInputSnapshotService.Bonus> bonuses,
        List<com.peoplebase.api.payroll.dto.PayrollMealScheduleDtos.Policy> mealSchedules) {}
