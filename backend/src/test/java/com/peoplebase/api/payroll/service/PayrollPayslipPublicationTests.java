package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.WorkflowGrantResolver.Proof;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.dto.PayrollPayslipDtos.*;
import com.peoplebase.api.payroll.repository.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("unit")
class PayrollPayslipPublicationTests {
    private final PayrollPayslipDocumentStore documents = mock(PayrollPayslipDocumentStore.class);
    private final PayrollPayslipArchive archive = mock(PayrollPayslipArchive.class);
    private final PayrollPayslipRenderer renderer = mock(PayrollPayslipRenderer.class);
    private final PayrollPayslipStore slips = mock(PayrollPayslipStore.class);
    private final PayrollPayslipFoundation access = mock(PayrollPayslipFoundation.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final Version version = mock(Version.class);
    private final Detail detail = mock(Detail.class);
    private final PayrollPayslipPublicationService service = new PayrollPayslipPublicationService(transactions,
            mock(PayrollRunStore.class), access, slips, documents, mock(PayrollCommandStore.class),
            archive, renderer, mock(PayrollFoundation.class));

    private void prepare(String previous, boolean selected) {
        when(transactions.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        when(access.staff("actor", 1, List.of(2L), "payroll.publish", true))
                .thenReturn(new PayrollPayslipFoundation.Authority(5, mock(Proof.class), null));
        when(slips.version(1, 2, 3)).thenReturn(version);
        when(version.payslipId()).thenReturn(4L);
        when(version.complete()).thenReturn(true);
        when(version.selected()).thenReturn(selected);
        when(version.runStatus()).thenReturn("APPROVED");
        when(slips.detail(version)).thenReturn(detail);
        if (previous != null) {
            when(documents.latest(4)).thenReturn(new Document(4, 1, previous, "v1", Instant.EPOCH, 5L));
        }
    }

    private Publication change(int revision, Operation action) {
        return service.change(1, 2, 3, new Publish(UUID.randomUUID(), revision, action, "  Decision  "), "actor");
    }

    @ParameterizedTest
    @CsvSource({",0,PUBLISH", "PUBLISH,1,REPLACE", "REPLACE,1,WITHDRAW", "WITHDRAW,1,PUBLISH"})
    void appendsNextRevisionAndOnlyRendersPublishedContent(String previous, int revision, Operation action) {
        prepare(previous, true);
        var before = documents.latest(4);
        var after = new Document(4, revision + 1, action.name(), "v1", Instant.EPOCH, 5L);
        when(documents.latest(4)).thenReturn(before, after);
        var file = new PayrollPayslipArchive.Stored("document.html", "digest", 1);
        if (action != Operation.WITHDRAW) {
            byte[] html = {1};
            when(renderer.render(detail, revision + 1)).thenReturn(html);
            when(archive.write(html)).thenReturn(file);
        }
        assertThat(change(revision, action)).isEqualTo(new Publication(1, 2, 3, after));
        verify(access).staff("actor", 1, List.of(2L), "payroll.view_payslip", false);
        verify(documents).append(version, revision + 1, action,
                action == Operation.WITHDRAW ? null : file, 5, "Decision");
        if (action == Operation.WITHDRAW) verifyNoInteractions(renderer, archive);
    }

    @ParameterizedTest
    @CsvSource({",0,REPLACE,true", "PUBLISH,1,PUBLISH,true", "WITHDRAW,1,WITHDRAW,true",
            "WITHDRAW,1,REPLACE,true", "PUBLISH,0,REPLACE,true", ",0,PUBLISH,false"})
    void refusesInvalidTransitionsBeforeCreatingFiles(String previous, int revision, Operation action, boolean selected) {
        prepare(previous, selected);
        assertThatThrownBy(() -> change(revision, action)).isInstanceOf(ConflictException.class);
        verifyNoInteractions(renderer, archive);
        verify(documents, never()).append(any(), anyInt(), any(), any(), anyLong(), anyString());
    }
}
