package com.peoplebase.api.payroll.service;

import static com.peoplebase.api.payroll.service.PayrollKpiBonusReconciliationService.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.peoplebase.api.payroll.repository.PayrollKpiBonusSourceStore.Evidence;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("legacy")
class PayrollKpiBonusReconciliationTests {
    private final Candidate current = new Candidate(1, 10, 2, List.of());

    @Test
    void distinguishesRepeatFromChangedClaimEvenAcrossPayoutPeriods() {
        var evidence = List.of(new Evidence(1, 10, 2, true, false, true, true),
                new Evidence(2, 11, 3, true, false, true, false),
                new Evidence(3, 12, 1, false, false, true, false));
        var result = reconcile(7, 8, List.of(current, new Candidate(2, 11, 3, List.of())), evidence);
        assertThat(result.entries()).hasSize(3).allMatch(e -> e.status() == Status.BLOCKED);
        assertThat(result.entries().getFirst().blockers()).containsExactly("KPI_ALREADY_CLAIMED");
        assertThat(result.entries().getLast().blockers()).containsExactly("KPI_CLAIM_SOURCE_CHANGED");
        assertThat(result.blockers()).containsExactly("KPI_ALREADY_CLAIMED", "KPI_CLAIM_SOURCE_CHANGED");
    }

    @Test
    void blocksDuplicateMissingOrMismatchedPublication() {
        var row = new Evidence(1, 10, 2, true, false, false, false);
        assertThat(reconcile(7, 8, List.of(current, current), List.of(row)).blockers())
                .containsExactly("KPI_DUPLICATE_AWARD");
        assertThat(reconcile(7, 8, List.of(current), List.of()).blockers()).containsExactly("KPI_SOURCE_MISMATCH");
        assertThat(reconcile(7, 8, List.of(new Candidate(1, 10, 1, List.of())), List.of(row)).blockers())
                .containsExactly("KPI_SOURCE_MISMATCH");
    }

    @Test
    void supersededReviewDoesNotMakeExistingClaimDisappear() {
        var row = new Evidence(1, 10, 2, true, false, true, true);
        assertThat(reconcile(7, 8, List.of(), List.of(row)).blockers())
                .containsExactly("KPI_STALE_REVIEW", "KPI_CLAIM_SOURCE_CHANGED");
    }
}
