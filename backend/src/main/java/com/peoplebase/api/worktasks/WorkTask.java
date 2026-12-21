package com.peoplebase.api.worktasks;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record WorkTask(Kind kind, long requestId, String reference, Person employee, String step,
                       Instant submittedAt, LocalDate firstDate, LocalDate lastDate,
                       String detail, BigDecimal amount) {
    public enum Kind { ATTENDANCE, LEAVE, OVERTIME }
    public record Person(long id, String name, String code) {}
}
