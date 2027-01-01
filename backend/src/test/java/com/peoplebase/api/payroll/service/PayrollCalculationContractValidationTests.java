package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.*;
import com.peoplebase.api.payroll.repository.*;
import com.peoplebase.api.common.exception.ConflictException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("unit")
class PayrollCalculationContractValidationTests {
    final PayrollPlanEligibilityService eligibility=mock(PayrollPlanEligibilityService.class);
    final PayrollEmployeeSnapshotStore rows=mock(PayrollEmployeeSnapshotStore.class);
    final WorkCreditScheduleResolver schedules=mock(WorkCreditScheduleResolver.class);
    final PayrollContractEquivalence equivalence=mock(PayrollContractEquivalence.class);
    final PayrollCalculationFoundation service=new PayrollCalculationFoundation(mock(PayrollFoundation.class),mock(AuthorizationService.class),
        mock(WorkflowGrantResolver.class),mock(CompensationFoundation.class),mock(PayrollPlanFoundation.class),mock(PayrollInputFoundation.class),
        eligibility,rows,schedules,equivalence);
    final LocalDate date=LocalDate.of(2026,12,27);
    final PayrollContractStore.Contract frozen=new PayrollContractStore.Contract(901,1,"FIXED_TERM","ACTIVE",date.minusDays(2),date.plusDays(2),null);
    final PayrollContractStore.Contract current=new PayrollContractStore.Contract(901,2,"FIXED_TERM","EXPIRED",date.minusDays(2),date.plusDays(2),null);
    final PayrollCalculationSnapshot source=mock(PayrollCalculationSnapshot.class,RETURNS_DEEP_STUBS);
    final PayrollPlanEligibilityService.Candidate candidate=mock(PayrollPlanEligibilityService.Candidate.class,RETURNS_DEEP_STUBS);
    void setup(boolean proof) {
        when(source.policy().periodId()).thenReturn(4L);when(source.start()).thenReturn(date);when(source.end()).thenReturn(date);
        var day=new PayrollEmployeeSnapshotService.Day(108,date,3,null,11,1,frozen,List.of());
        when(source.employees()).thenReturn(List.of(day));
        var work=mock(PayrollWorkCreditSnapshotService.Employee.class);when(work.employeeId()).thenReturn(108L);when(work.days()).thenReturn(List.of());
        when(source.work()).thenReturn(List.of(work));
        when(eligibility.candidates(4,null)).thenReturn(List.of(candidate));
        when(candidate.employee()).thenReturn(108L);when(candidate.date()).thenReturn(date);when(candidate.compensationCovered()).thenReturn(true);
        when(candidate.evaluation().source().membership().assignmentId()).thenReturn(11L);
        when(candidate.evaluation().source().membership().sourcePolicyVersion()).thenReturn(1);
        when(candidate.evaluation().source().context().contract()).thenReturn(current);
        when(candidate.evaluation().source().context().employment().statusPeriodId()).thenReturn(3L);
        when(rows.rows(4,108)).thenReturn(List.of());when(schedules.resolve(any())).thenReturn(List.of());
        when(equivalence.equivalent(7,108,date,frozen,current)).thenReturn(proof);
    }
    @Test void calculationReviewAndApprovalSharedValidationPassesExactSnapshotAndSourceIdentityToProof() {
        setup(true);assertThatCode(()->service.verifyEmployees(7,source)).doesNotThrowAnyException();
        verify(equivalence).equivalent(7,108,date,frozen,current);
    }
    @Test void missingOrInvalidNaturalExpiryProofRemainsStale() {
        setup(false);assertThatThrownBy(()->service.verifyEmployees(7,source)).isInstanceOf(ConflictException.class);
        verify(equivalence).equivalent(7,108,date,frozen,current);
    }
    @Test void expiryEquivalenceNeverOverridesUnrelatedPlanRevisionChanges() {
        setup(true);when(candidate.evaluation().source().membership().sourcePolicyVersion()).thenReturn(2);
        assertThatThrownBy(()->service.verifyEmployees(7,source)).isInstanceOf(ConflictException.class);
        verifyNoInteractions(equivalence);
    }
}
