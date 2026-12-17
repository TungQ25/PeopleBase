package com.peoplebase.api.payroll.service;

import static com.peoplebase.api.payroll.service.PayrollOvertimeEligibilityService.evaluate;
import static org.assertj.core.api.Assertions.assertThat;

import com.peoplebase.api.payroll.repository.PayrollContractStore.Contract;
import com.peoplebase.api.payroll.repository.PayrollOvertimeSourceStore.Detail;
import com.peoplebase.api.payroll.repository.PayrollParticipationStore.Membership;
import com.peoplebase.api.payroll.service.PayrollOvertimePostingService.Check;
import com.peoplebase.api.payroll.service.PayrollOvertimePostingService.Status;
import com.peoplebase.api.payroll.service.PayrollOvertimeSourceResolver.Source;
import com.peoplebase.api.payroll.service.PayrollPlanEligibilityService.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("legacy")
class PayrollOvertimeEligibilityTests {
    private static final LocalDate DATE = LocalDate.of(2031, 2, 3);

    private Check grant(String type, Integer revision, BigDecimal multiplier) {
        var detail = new Detail(1, 2, 3, DATE, 4, 5, "NORMAL_WORKING_DAY", "PAID",
                "CONFIRMED", 1, null, type, revision, multiplier);
        return new Check(new Source(detail, List.of()), Status.PAID_GRANT, 6L, List.of());
    }

    private Candidate candidate() {
        var membership = new Membership(DATE, "A", 1, 2L, 1, false);
        var employment = new PayrollEmploymentResolver.Day(DATE, PayrollEmploymentResolver.Result.ACTIVE, 3L, 4L);
        var contract = new Contract(5, 1, "FIXED_TERM", "ACTIVE", DATE, DATE.plusMonths(1), null);
        var day = new PayrollParticipationResolver.Day(membership, PayrollContractResolver.resolveDay(employment, contract),
                PayrollParticipationResolver.Result.PARTICIPATING);
        return new Candidate(1, DATE, true, true, true, new Evaluation(day, Outcome.ELIGIBLE, List.of()));
    }

    @Test
    void invalidWindowOrPolicyNeverSuppliesMultiplier() {
        var day = candidate();
        var missing = evaluate(grant("REGULAR", null, BigDecimal.TEN), day, false);
        assertThat(missing.blockers()).containsExactly("OT_POLICY_NOT_EFFECTIVE");
        assertThat(missing.multiplier()).isNull();
        for (var value : new BigDecimal[]{null, BigDecimal.ZERO, BigDecimal.ONE.negate()}) {
            var invalid = evaluate(grant("REGULAR", 1, value), day, false);
            assertThat(invalid.blockers()).containsExactly("OT_INVALID_MULTIPLIER");
            assertThat(invalid.multiplier()).isNull();
        }
    }

    @Test
    void employmentAndTypeRestrictionsApplyEvenWithLivePosting() {
        var rate = new BigDecimal("1.75");
        var outside = evaluate(grant("REGULAR", 1, rate), null, false);
        assertThat(outside.blockers()).containsExactly("OT_OUTSIDE_EMPLOYMENT");
        assertThat(outside.multiplier()).isNull();
        var contractor = evaluate(grant("CONTRACTOR", 1, rate), candidate(), false);
        assertThat(contractor.blockers()).containsExactly("OT_INELIGIBLE_EMPLOYEE_TYPE");
        assertThat(contractor.multiplier()).isNull();
        assertThat(evaluate(grant("PART_TIME", 1, rate), candidate(), false).multiplier()).isEqualByComparingTo(rate);
    }
}
