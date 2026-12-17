package com.peoplebase.api.payroll.service;

import static com.peoplebase.api.payroll.enums.PayrollPeriodStatus.*;
import static com.peoplebase.api.payroll.service.PayrollKpiBonusCutoffService.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.peoplebase.api.payroll.repository.PayrollKpiBonusSourceStore.Cutoff;
import java.time.Instant;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("legacy")
class PayrollKpiBonusCutoffTests {
    @Test
    void onlyStrictlyEarlierApprovalMeetsKnownCutoff() {
        var first = Instant.parse("2031-02-28T17:00:00Z");
        var cutoff = new Cutoff(first, false);
        assertThat(classify(OPEN, cutoff, first.minusNanos(1000))).isEqualTo(Timing.BEFORE_CUTOFF);
        assertThat(classify(OPEN, cutoff, first)).isEqualTo(Timing.MISSED_CUTOFF);
        assertThat(classify(INPUT_LOCKED, cutoff, first.plusNanos(1000))).isEqualTo(Timing.MISSED_CUTOFF);
        assertThat(classify(OPEN, new Cutoff(null, true), first)).isEqualTo(Timing.UNKNOWN);
        assertThat(classify(CALCULATED, new Cutoff(null, false), first)).isEqualTo(Timing.UNKNOWN);
    }
}
