package com.peoplebase.api.payroll.service;

import static com.peoplebase.api.payroll.enums.PayrollPeriodStatus.*;
import static com.peoplebase.api.payroll.service.PayrollInputLockFoundation.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.auth.service.AuthorizationService.EmployeeAccess;
import com.peoplebase.api.auth.service.WorkflowGrantResolver;
import com.peoplebase.api.auth.service.WorkflowGrantResolver.Proof;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.payroll.enums.PayrollPeriodStatus;
import com.peoplebase.api.payroll.repository.PayrollInputLockStore;
import com.peoplebase.api.payroll.repository.PayrollInputLockStore.Period;
import com.peoplebase.api.payroll.service.PayrollFoundation.Target;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.access.AccessDeniedException;

@Tag("legacy")
class PayrollInputLockFoundationTests {
    private final LocalDate start = LocalDate.of(2028, 2, 1);
    private final Instant first = Instant.parse("2028-03-01T00:00:00Z");
    private final PayrollFoundation payroll = mock(PayrollFoundation.class);
    private final PayrollInputLockStore store = mock(PayrollInputLockStore.class);
    private final AuthorizationService auth = mock(AuthorizationService.class);
    private final WorkflowGrantResolver grants = mock(WorkflowGrantResolver.class);
    private final PayrollInputLockFoundation service = new PayrollInputLockFoundation(payroll, store, auth, grants);
    private final Proof proof = new Proof("ROLE", "ORGANIZATION", 4L, 5L, 6L, null);

    private Period period(PayrollPeriodStatus status, Long snapshot, Instant cutoff, boolean unknown) {
        return new Period(1, "FEB", "A", start, start.plusDays(28), 3, status, snapshot, cutoff, unknown);
    }

    @Test
    void onlyOpenCanLockAndOnlyInputLockedCanUnlock() {
        for (var status : PayrollPeriodStatus.values()) {
            var p = period(status, status == OPEN ? null : 2L, first, false);
            for (var action : Action.values()) {
                var error = catchThrowable(() -> validate(p, action));
                if ((status == OPEN && action == Action.LOCK) || (status == INPUT_LOCKED && action == Action.UNLOCK))
                    assertThat(error).isNull();
                else assertThat(error).isInstanceOf(ConflictException.class);
            }
        }
    }

    @Test
    void rejectsMissingEvidenceUnknownHistoryAndShortMonth() {
        assertThatThrownBy(() -> validate(period(OPEN, null, null, true), Action.LOCK))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> validate(period(INPUT_LOCKED, 2L, null, false), Action.UNLOCK))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> validate(period(INPUT_LOCKED, null, first, false), Action.UNLOCK))
                .isInstanceOf(ConflictException.class);
        var shortMonth = new Period(1, "FEB", "A", start, start.plusDays(27), 3, OPEN, null, null, false);
        assertThatThrownBy(() -> validate(shortMonth, Action.LOCK)).isInstanceOf(ConflictException.class);
    }

    @Test
    void rejectsUnlockBeforeReadingPeriodWithoutSpecificGrant() {
        var actor = mock(Access.class);
        when(payroll.lockActor("hr")).thenReturn(actor);
        when(grants.organizationRole(actor, "payroll.unlock_input")).thenThrow(AuthorizationService.denied());
        assertThatThrownBy(() -> service.begin("hr", 1, Action.UNLOCK)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(store);
    }

    @Test
    void checksHistoricalAndCurrentProtectionAndPinsGrantAcrossWaits() {
        var actor = mock(Access.class);
        when(actor.accountId()).thenReturn(9L);
        when(actor.date()).thenReturn(start.plusMonths(1));
        when(payroll.lockActor("hr")).thenReturn(actor);
        when(store.lockPeriod(1)).thenReturn(period(OPEN, null, null, false));
        when(grants.organizationRole(actor, "payroll.lock_input")).thenReturn(proof);
        var ctx = service.begin("hr", 1, Action.LOCK);
        var old = new EmployeeAccess(actor, 7L, null, true);
        var now = new EmployeeAccess(actor, 7L, null, true);
        when(auth.employeeAccess(actor, 7L, start)).thenReturn(old);
        when(auth.employeeAccess(actor, 7L, actor.date())).thenReturn(now);
        var targets = List.of(new Target(7, start), new Target(7, start));
        when(grants.scopedRole(actor, "payroll.update_protected", List.of(old, now)))
                .thenThrow(AuthorizationService.denied()).thenReturn(proof);
        assertThatThrownBy(() -> service.authorize("hr", ctx, targets)).isInstanceOf(AccessDeniedException.class);
        assertThat(service.authorize("hr", ctx, targets).protectedGrant()).isEqualTo(proof);
        assertThatThrownBy(() -> service.authorize("hr", ctx, List.of())).isInstanceOf(AccessDeniedException.class);
        when(grants.organizationRole(actor, "payroll.lock_input"))
                .thenReturn(new Proof("ROLE", "ORGANIZATION", 8L, 5L, 6L, null));
        assertThatThrownBy(() -> service.authorize("hr", ctx, targets)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void readsFirstLockIndependentOfCurrentSnapshot() {
        var jdbc = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:inputLock;DB_CLOSE_DELAY=-1"));
        jdbc.execute("""
                create table payroll_periods(id bigint, code varchar, plan_code varchar, start_date date,
                    end_date date, policy_id bigint, status varchar, input_snapshot_id bigint,
                    first_input_locked_at timestamp with time zone, input_lock_history_unknown boolean)
                """);
        jdbc.update("insert into payroll_periods values (1,'FEB','A',?,?,3,'OPEN',null,null,false)",
                start, start.plusDays(28));
        var reader = new PayrollInputLockStore(jdbc);
        assertThat(reader.lockPeriod(1)).isEqualTo(period(OPEN, null, null, false));
        jdbc.update("update payroll_periods set first_input_locked_at = timestamp with time zone '2028-03-01 07:00:00+07'");
        assertThat(reader.lockPeriod(1)).isEqualTo(period(OPEN, null, first, false));
        assertThatThrownBy(() -> reader.lockPeriod(2)).isInstanceOf(ResourceNotFoundException.class);
    }
}
