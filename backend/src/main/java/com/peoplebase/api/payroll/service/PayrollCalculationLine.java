package com.peoplebase.api.payroll.service;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Source ID is an owner-domain identity; the writer resolves its exact snapshot reference. */
public record PayrollCalculationLine(long employeeId, String component, String direction, BigDecimal amount,
        Source source, BigDecimal quantity, BigDecimal rate, BigDecimal multiplier, String formula,
        Integer standardPeriodMinutes, Integer payableSegmentMinutes) {
    public record Source(String kind, long id, LocalDate from, LocalDate toExclusive) {}
}
