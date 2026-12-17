package com.peoplebase.api.payroll.service;

import static com.peoplebase.api.payroll.service.PayrollOvertimeReconciliationService.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.peoplebase.api.payroll.repository.PayrollOvertimeSourceStore.*;
import com.peoplebase.api.payroll.service.PayrollOvertimeEligibilityService.Evaluation;
import com.peoplebase.api.payroll.service.PayrollOvertimeEligibilityService.Outcome;
import com.peoplebase.api.payroll.service.PayrollOvertimePostingService.Check;
import com.peoplebase.api.payroll.service.PayrollOvertimeSourceResolver.Source;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("legacy")
class PayrollOvertimeReconciliationTests {
    private Evaluation paid(long id) {
        var current = new Confirmation(id, 2, "CONFIRMED", "PAID", 4, 5, 6L, null, null, null,
                BigDecimal.TEN, false, false, id + 10, null, true);
        var detail = new Detail(1, id, 3, LocalDate.of(2030, 1, 2), 4, 5, "NORMAL_WORKING_DAY",
                "PAID", "CONFIRMED", 2, current, "REGULAR", 1, BigDecimal.valueOf(2));
        var check = new Check(new Source(detail, List.of()), PayrollOvertimePostingService.Status.PAID_GRANT,
                current.grantId(), List.of());
        return new Evaluation(check, Outcome.ELIGIBLE, 1L, 2L, BigDecimal.valueOf(2), List.of(), false);
    }

    @Test
    void snapshotKeepsPaidConfirmationAndRejectsDuplicateSourceAcrossGroups() {
        var input = new PayrollOvertimeEligibilityService.Result(1, null, List.of(paid(1), paid(2)));
        var ready = reconcile(input, List.of(), List::of);
        var ids = new java.util.HashSet<Long>();
        var items = PayrollInputSnapshotService.paidDetails(ready, ids);
        assertThat(items).hasSize(2);
        var first = items.getFirst();
        assertThat(first.detail().current().grantId()).isEqualTo(11L);
        assertThat(first.detail().current().seconds()).isEqualByComparingTo("10");
        assertThat(first.multiplier()).isEqualByComparingTo("2");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> PayrollInputSnapshotService.paidDetails(ready, ids))
                .isInstanceOf(com.peoplebase.api.common.exception.ConflictException.class);
        var claimed = reconcile(input, List.of(new Claim(1, 1, 11)), List::of);
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                PayrollInputSnapshotService.paidDetails(claimed, new java.util.HashSet<>()))
                .isInstanceOf(com.peoplebase.api.common.exception.ConflictException.class);
    }

    @Test
    void rejectsBothDuplicatesAndDistinguishesChangedClaimFromRepeat() {
        var input = new PayrollOvertimeEligibilityService.Result(1, null, List.of(paid(1), paid(1), paid(2), paid(3)));
        var report = reconcile(input, List.of(new Claim(2, 2, 12), new Claim(3, 99, 42)),
                () -> { throw new AssertionError("No unclaimed grant"); });
        assertThat(report.entries()).hasSize(4).allMatch(e -> e.status() == Status.BLOCKED);
        assertThat(report.blockers()).containsExactly("OT_DUPLICATE_DETAIL", "OT_ALREADY_CLAIMED", "OT_CLAIM_SOURCE_CHANGED");
    }

    @Test
    void sharesOnlyCurrentMonthlyBasisAcrossDistinctPaidDetails() {
        var input = new PayrollOvertimeEligibilityService.Result(1, null, List.of(paid(1), paid(2)));
        var calls = new AtomicInteger();
        var blocked = reconcile(input, List.of(), () -> {
            calls.incrementAndGet();
            return List.of("OT_ACTUAL_HOURS_ZERO");
        });
        assertThat(calls.get()).isOne();
        assertThat(blocked.blockers()).containsExactly("OT_ACTUAL_HOURS_ZERO");
        assertThat(blocked.entries()).allMatch(e -> e.status() == Status.BLOCKED);
        assertThat(reconcile(input, List.of(), List::of).entries()).hasSize(2).allMatch(e -> e.status() == Status.READY);
    }
}
