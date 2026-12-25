package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.WorkflowGrantResolver.Proof;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.dto.PayrollRunDtos.*;
import com.peoplebase.api.payroll.repository.*;
import com.peoplebase.api.payroll.service.PayrollRunFoundation.Action;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.transaction.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("unit")
class PayrollRunDecisionTests {
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final TransactionStatus tx = mock(TransactionStatus.class);
    private final PayrollRunFoundation access = mock(PayrollRunFoundation.class);
    private final PayrollRunStore store = mock(PayrollRunStore.class);
    private final PayrollCommandStore commands = mock(PayrollCommandStore.class);
    private final PayrollCalculationStore snapshots = mock(PayrollCalculationStore.class);
    private final PayrollPolicyDecision decisions = mock(PayrollPolicyDecision.class);
    private final PayrollRunService service = new PayrollRunService(transactions, access, store, commands,
            mock(PayrollCalculationService.class), mock(PayrollIssueStore.class), mock(PayrollFoundation.class),
            mock(PayrollInputLockService.class), snapshots, mock(PayrollCalculationFoundation.class),
            mock(PayrollCalculationResultStore.class), mock(PayrollApproverResolver.class), decisions, Clock.systemUTC());

    private final Change change = new Change(UUID.randomUUID(), 4L, 3, 1, "Verify totals", null);
    private final Period period = new Period(1, "IN_REVIEW", 4, 10L, null, 2L, 3, 1);
    private final Run run = new Run(10, 1, 2, 3, "IN_REVIEW", 1, "M01/1", 7, Instant.EPOCH,
            8L, Instant.EPOCH, null, null, BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.TEN, true, false, true);

    private void prepare(Action action) {
        when(transactions.getTransaction(any())).thenReturn(tx);
        when(access.begin("actor", action, true)).thenReturn(9L);
        when(store.period(1, true)).thenReturn(period);
        when(access.authorize("actor", period, action))
                .thenReturn(new PayrollRunFoundation.Authority(9, action, mock(Proof.class), null));
        when(store.run(1, 1)).thenReturn(run);
    }

    @Test
    void rejectionRetiresRunAndClearsSelectionWithoutLosingSnapshot() {
        prepare(Action.REVIEW);
        when(store.transition(period, "INPUT_LOCKED", null, null))
                .thenReturn(new Period(1, "INPUT_LOCKED", 5, null, null, 2L, 3, 1));
        var receipt = service.reject(1, change, "actor");
        assertThat(receipt).isEqualTo(new Receipt(1, "INPUT_LOCKED", 5, 10L, 1, 2L, 3, true, null));
        verify(store).supersede(run);
        verify(store).event(1, 10L, "REJECT", 9, change.reason());
        verify(transactions).commit(tx);
    }

    @Test
    void concurrentTransitionAfterSupersedeRequestsRollbackAndReturnsConflict() {
        prepare(Action.REVIEW);
        when(store.transition(period, "INPUT_LOCKED", null, null))
                .thenThrow(new ConcurrencyFailureException("Concurrent change"));
        assertThatThrownBy(() -> service.reject(1, change, "actor")).isInstanceOf(ConflictException.class);
        var order = inOrder(transactions, store);
        order.verify(transactions).getTransaction(argThat(def ->
                def.getIsolationLevel() == TransactionDefinition.ISOLATION_SERIALIZABLE));
        order.verify(store).supersede(run);
        order.verify(transactions).rollback(tx);
        verify(transactions, never()).commit(any());
        verify(store, never()).event(anyLong(), any(), anyString(), anyLong(), anyString());
    }

    @Test
    void nonIndependentActorCannotApproveEvenWithEvidence() {
        prepare(Action.APPROVE);
        when(store.independent(10, 9)).thenReturn(false);
        var input = new Change(UUID.randomUUID(), 4L, 3, 1, "Approve", 20L);
        assertThatThrownBy(() -> service.approve(1, input, "actor")).isInstanceOf(BusinessRuleException.class);
        verify(store).independent(10, 9);
        verifyNoInteractions(decisions, snapshots);
        verify(transactions).rollback(tx);
    }

    @Test
    void independentActorStillNeedsDecisionEvidence() {
        prepare(Action.APPROVE);
        when(store.independent(10, 9)).thenReturn(true);
        assertThatThrownBy(() -> service.approve(1, change, "actor")).isInstanceOf(BusinessRuleException.class);
        verify(store).independent(10, 9);
        verifyNoInteractions(snapshots);
        verify(transactions).rollback(tx);
    }
}
