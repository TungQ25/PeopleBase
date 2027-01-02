package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.performance.service.KPIBonusPayoutGateway.Context;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.sql.ResultSet;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@Tag("unit")
class NativeKPIBonusPayoutGatewayTests {
    final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    final PayrollPlanEligibilityService plans=mock(PayrollPlanEligibilityService.class);
    final com.peoplebase.api.performance.service.KPIBonusPeriodVisibility visibility=mock(com.peoplebase.api.performance.service.KPIBonusPeriodVisibility.class);
    final NativeKPIBonusPayoutGateway gateway=new NativeKPIBonusPayoutGateway(jdbc,plans,visibility);
    final Context context=new Context(10,20,30,"PAYOUT");
    final ResultSet rs=mock(ResultSet.class);
    NativeKPIBonusPayoutGatewayTests()throws Exception {
        when(rs.getLong(1)).thenReturn(50L);when(rs.getString(2)).thenReturn("PAYOUT");when(rs.getString(6)).thenReturn("OPEN");
        when(rs.getObject(3,LocalDate.class)).thenReturn(LocalDate.of(2031,1,1));when(rs.getObject(4,LocalDate.class)).thenReturn(LocalDate.of(2031,1,31));when(rs.getObject(5,LocalDate.class)).thenReturn(LocalDate.of(2031,2,5));
        doAnswer(i->{RowMapper<?> mapper=i.getArgument(1);return List.of(mapper.mapRow(rs,0));}).when(jdbc).query(contains("from payroll_periods where code"),any(RowMapper.class),any(Object[].class));
        when(jdbc.queryForObject(contains("from performance_review_versions v"),eq(Boolean.class),any(Object[].class))).thenReturn(true);
        when(jdbc.queryForObject(contains("from employees e"),eq(Boolean.class),any(Object[].class))).thenReturn(true);
        when(jdbc.queryForObject(contains("from payroll_source_snapshots where period_id"),eq(Boolean.class),any(Object[].class))).thenReturn(false);
        when(plans.evaluate(50,10)).thenReturn(new PayrollPlanEligibilityService.Summary(50,10,PayrollPlanEligibilityService.Outcome.ELIGIBLE,1,List.of(),List.of()));
        when(plans.acceptsInput(50,10)).thenReturn(true);when(plans.candidates(50,10L)).thenReturn(List.of());
    }
    @AfterEach void resetReadOnly(){TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);}
    @Test void proofKeepsExactTargetAndFinancialScopeWithoutWritingClaims(){
        var p=gateway.lockAndVerify(context);assertThat(p.context()).isEqualTo(context);assertThat(p.eligible()).isTrue();assertThat(p.claimed()).isFalse();assertThat(p.frozenDependency()).isFalse();
        assertThat(p.scopeDates()).hasSize(31).contains(LocalDate.of(2031,1,1),LocalDate.of(2031,1,31));assertThat(p.period().payoutTarget()).isEqualTo(LocalDate.of(2031,2,5));
        assertThat(p.digest()).matches("[0-9a-f]{64}");verify(jdbc,never()).update(anyString(),any(Object[].class));verify(jdbc,never()).execute(anyString());
    }
    @Test void firstLockRemainsCutoffEvenWhenPeriodIsOpenAgain()throws Exception {
        when(rs.getObject(7,OffsetDateTime.class)).thenReturn(OffsetDateTime.parse("2031-01-31T01:00:00Z"));
        var p=gateway.lockAndVerify(context);assertThat(p.period().status()).isEqualTo("OPEN");assertThat(p.eligible()).isFalse();assertThat(p.firstInputLockedAt()).isNotNull();
    }
    @Test void unknownHistoryAndMissingReviewAreNotDefaultEligibility()throws Exception {
        when(rs.getBoolean(8)).thenReturn(true);assertThat(gateway.lockAndVerify(context).eligible()).isFalse();
        when(rs.getBoolean(8)).thenReturn(false);when(jdbc.queryForObject(contains("from performance_review_versions v"),eq(Boolean.class),any(Object[].class))).thenReturn(false);
        assertThat(gateway.lockAndVerify(context).eligible()).isFalse();
    }
    @Test void nativeCompensationAndCohortGateIsNotReplacedByASummary(){when(plans.acceptsInput(50,10)).thenReturn(false);assertThat(gateway.lockAndVerify(context).eligible()).isFalse();}
    @Test void claimsAndFrozenSourcesAreReturnedIndependently(){
        when(jdbc.queryForList(contains("from payroll_earning_claims c"),any(Object[].class))).thenReturn(List.of(Map.of("item_id",90L)));
        when(jdbc.queryForList(contains("from payroll_source_references r"),any(Object[].class))).thenReturn(List.of(Map.of("snapshot_id",80L)));
        var p=gateway.lockAndVerify(context);assertThat(p.claimed()).isTrue();assertThat(p.frozenDependency()).isTrue();
    }
    @Test void readOnlyCallerCannotMintLockedProof(){TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);assertThatThrownBy(()->gateway.lockAndVerify(context)).isInstanceOf(ConflictException.class);verifyNoInteractions(jdbc,plans);}
    @Test void financialScopeIsFilteredBeforeNativeEligibilityIsQueried()throws Exception {
        var actor=mock(com.peoplebase.api.auth.service.AuthorizationService.Access.class);
        when(visibility.access(any())).thenReturn(actor);
        doAnswer(i->{RowMapper<?> mapper=i.getArgument(1);return List.of(mapper.mapRow(rs,0));}).when(jdbc).query(contains("from payroll_periods where status"),any(RowMapper.class));
        assertThat(gateway.periods(10,20,30)).isEmpty();
        verify(visibility).visible(eq(actor),eq(10L),any());verifyNoInteractions(plans);
        verify(jdbc,never()).queryForObject(anyString(),eq(Boolean.class),any(Object[].class));
    }
}
