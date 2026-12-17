package com.peoplebase.api.payroll.service;

import static com.peoplebase.api.payroll.service.PayrollKpiBonusEligibilityService.evaluate;
import static org.assertj.core.api.Assertions.assertThat;

import com.peoplebase.api.payroll.repository.PayrollContractStore.Contract;
import com.peoplebase.api.payroll.repository.PayrollKpiBonusSourceStore.Source;
import com.peoplebase.api.payroll.repository.PayrollParticipationStore.Membership;
import com.peoplebase.api.payroll.service.PayrollPlanEligibilityService.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("legacy")
class PayrollKpiBonusEligibilityTests {
    private Source source(boolean policy, boolean tier) {
        return new Source(1, 2, 3, 1, 4, 5, 1, 6, 1, 7, 8, Instant.EPOCH, true, false, policy, tier);
    }

    @Test
    void retainsIndependentPolicyTierAndPopulationIssues() {
        var excluded = new Summary(1, 2, Outcome.EXCLUDED, 0, List.of(), List.of());
        assertThat(evaluate(source(false, true), excluded).blockers())
                .containsExactly("KPI_INVALID_BONUS_POLICY", "KPI_OUTSIDE_PAYROLL_POPULATION");
        assertThat(evaluate(source(true, false), excluded).blockers())
                .containsExactly("KPI_INVALID_BONUS_TIER", "KPI_OUTSIDE_PAYROLL_POPULATION");
    }

    @Test
    void payrollParticipationAloneCannotQualifyProbationOrCeo() {
        var date = LocalDate.of(2031, 2, 1);
        var membership = new Membership(date, "A", 1, 2L, 1, false);
        var active = new PayrollEmploymentResolver.Day(date, PayrollEmploymentResolver.Result.ACTIVE, 1L, 2L);
        var contract = new Contract(3, 1, "PROBATION", "ACTIVE", date, date.plusMonths(1), null);
        var day = new PayrollParticipationResolver.Day(membership, PayrollContractResolver.resolveDay(active, contract),
                PayrollParticipationResolver.Result.PARTICIPATING);
        var ceo = new PayrollEmploymentResolver.Day(date.plusDays(1), PayrollEmploymentResolver.Result.CEO_EXCLUDED, 1L, 4L);
        var excluded = new PayrollParticipationResolver.Day(new Membership(ceo.date(), "A", 1, 2L, 1, false),
                PayrollContractResolver.resolveDay(ceo, null), PayrollParticipationResolver.Result.OUTSIDE_EMPLOYMENT);
        var plan = new Summary(1, 2, Outcome.ELIGIBLE, 1, List.of(), List.of(
                new Evaluation(day, Outcome.ELIGIBLE, List.of()), new Evaluation(excluded, Outcome.EXCLUDED, List.of())));
        assertThat(evaluate(source(true, true), plan).blockers())
                .containsExactly("KPI_PROBATION_CONTRACT", "KPI_CEO_EXCLUDED");
    }
}
