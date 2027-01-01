package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.WorkflowGrantResolver.Proof;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.repository.PayrollCalculationResultStore;
import com.peoplebase.api.payroll.repository.PayrollCalculationStore;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("unit")
class PayrollCalculationServiceTests {
    private Integer previousIsolation;
    @org.junit.jupiter.api.BeforeEach void consistentReadTransaction() {
        previousIsolation=TransactionSynchronizationManager.getCurrentTransactionIsolationLevel();
        TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }
    @org.junit.jupiter.api.AfterEach void restoreReadTransaction() {
        TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(previousIsolation);
    }
    @Test void previewRefusesReadCommittedOuterTransactionBeforeReadingSources() {
        TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        assertThatThrownBy(()->service.preview(1,3,"operator")).isInstanceOf(ConflictException.class)
            .hasMessage("Payroll preview requires a consistent native transaction.");
        verify(access).begin("operator",false);
        verifyNoInteractions(snapshots,store,work,net,audit);
    }

    private final PayrollCalculationFoundation access = mock(PayrollCalculationFoundation.class);
    private final PayrollCalculationStore snapshots = mock(PayrollCalculationStore.class);
    private final PayrollCalculationResultStore store = mock(PayrollCalculationResultStore.class);
    private final PayrollOfficialWorkCreditService work = mock(PayrollOfficialWorkCreditService.class);
    private final PayrollNetCalculator net = mock(PayrollNetCalculator.class);
    private final PayrollFoundation audit = mock(PayrollFoundation.class);
    private final PayrollCalculationService service = new PayrollCalculationService(access, snapshots, store, work,
            mock(PayrollCompensationCalculator.class), mock(PayrollEarningsCalculator.class), net, audit);
    private final PayrollCalculationStore.Captured captured =
            new PayrollCalculationStore.Captured(7, new byte[32], mock(PayrollCalculationSnapshot.class));
    private final PayrollNetCalculator.Result totals =
            new PayrollNetCalculator.Result(List.of(), BigDecimal.TEN, BigDecimal.ONE, BigDecimal.valueOf(9));

    private void locked(boolean write) {
        when(store.header(1, write)).thenReturn(new PayrollCalculationResultStore.Header(1, 7L, 3, "INPUT_LOCKED"));
        when(snapshots.load(1, 7)).thenReturn(captured);
        when(net.calculate(captured.source(), List.of())).thenReturn(totals);
    }

    @Test
    void previewReturnsPinnedTotalsWithoutWritingOrAuditing() {
        locked(false);
        var preview = service.preview(1, 3, "operator");
        assertThat(preview.snapshotId()).isEqualTo(7);
        assertThat(preview.snapshotVersion()).isEqualTo(3);
        assertThat(preview.result()).isSameAs(totals);
        verify(access).verifyEmployees(7,captured.source());
        verify(store).verifyFresh(7, null, false);
        verify(store, never()).persist(any(), any(), any(), any());
        verifyNoInteractions(audit);
    }

    @Test
    void stalePreviewVersionStopsBeforeReadingEmployeeData() {
        locked(false);
        assertThatThrownBy(() -> service.preview(1, 2, "operator")).isInstanceOf(ConflictException.class);
        verifyNoInteractions(snapshots, work, net, audit);
    }

    private PayrollCalculationResultStore.Run prepareWrite() {
        locked(true);
        var run = new PayrollCalculationResultStore.Run(10, 1, 7, 5, PayrollCalculationService.ENGINE_VERSION, "CALCULATED");
        when(access.begin("operator", true)).thenReturn(5L);
        when(access.authorize("operator", captured.source(), true))
                .thenReturn(new PayrollCalculationFoundation.Authority(5, mock(Proof.class), null));
        when(store.run(10, false)).thenReturn(run);
        when(store.run(10, true)).thenReturn(run);
        return run;
    }

    private PayrollCalculationService.Preview write() {
        Integer previous = TransactionSynchronizationManager.getCurrentTransactionIsolationLevel();
        try {
            TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
            return service.write(10, 3, "Calculate", "operator");
        } finally {
            TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(previous);
        }
    }

    @Test
    void completedRetryDoesNotDuplicateResultsOrAudit() {
        var run = prepareWrite();
        when(store.completed(10)).thenReturn(false, true);
        assertThat(write().result()).isSameAs(totals);
        assertThat(write().result()).isSameAs(totals);
        verify(store).persist(run, captured, List.of(), totals);
        verify(audit).recordAudit(eq(5L), eq("PAYROLL_CALCULATION_WRITE"), eq("PayrollRun"),
                eq(10L), eq("Calculate"), anyMap(), anyMap());
    }

    @Test
    void changedSourcePreventsWritingAndAuditing() {
        prepareWrite();
        var conflict = new ConflictException("Source changed");
        doThrow(conflict).when(store).verifyFresh(7, 10L, true);
        assertThatThrownBy(this::write).isSameAs(conflict);
        verifyNoInteractions(work, net, audit);
        verify(store, never()).persist(any(), any(), any(), any());
    }
}
