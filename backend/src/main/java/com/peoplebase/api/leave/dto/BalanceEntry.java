package com.peoplebase.api.leave.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** Amount and availableAfter use days for annual leave and seconds for compensatory leave. */
public record BalanceEntry(long entryNo, String kind, LocalDate businessDate, Instant recordedAt,
                           BigDecimal amount, BigDecimal availableAfter, Long sourceEntry,
                           Long reversedEntry, boolean correction, String reason) {}
