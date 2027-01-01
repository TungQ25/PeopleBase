package com.peoplebase.api.payroll.service;

import com.peoplebase.api.payroll.repository.PayrollContractStore.Contract;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.time.LocalDate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("unit")
class PayrollContractEquivalenceTests {
    final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    final PayrollContractEquivalence service=new PayrollContractEquivalence(jdbc);
    final LocalDate start=LocalDate.of(2026,12,1),end=LocalDate.of(2026,12,31);
    Contract row(long v,String status) { return new Contract(5,v,"FIXED_TERM",status,start,end,null); }
    @Test void exactSourceDoesNotNeedExpirationProof() {
        assertThat(service.equivalent(7,9,end,row(3,"ACTIVE"),row(3,"ACTIVE"))).isTrue();
        verifyNoInteractions(jdbc);
    }
    @Test void onlyOneActiveToExpiredVersionStepCanRequestProof() {
        assertThat(PayrollContractEquivalence.naturalCandidate(row(3,"ACTIVE"),row(4,"EXPIRED"))).isTrue();
        assertThat(PayrollContractEquivalence.naturalCandidate(row(3,"ACTIVE"),row(5,"EXPIRED"))).isFalse();
        assertThat(PayrollContractEquivalence.naturalCandidate(row(3,"ACTIVE"),row(4,"TERMINATED"))).isFalse();
        assertThat(PayrollContractEquivalence.naturalCandidate(row(3,"PENDING_EFFECTIVE"),row(4,"EXPIRED"))).isFalse();
    }
    @Test void missingProofNeverTurnsVersionMismatchIntoEquality() {
        assertThat(service.equivalent(7,9,end,row(3,"ACTIVE"),row(4,"EXPIRED"))).isFalse();
        verify(jdbc).queryForObject(eq("select payroll_contract_source_equivalent(?,?,?,cast(? as jsonb))"),eq(Boolean.class),eq(7L),eq(9L),eq(end),anyString());
    }
    @Test void changedTermsAndDatesNeverReachProofReader() {
        var changed=new Contract(5,4,"PROBATION","EXPIRED",start,end,null);
        assertThat(service.equivalent(7,9,end,row(3,"ACTIVE"),changed)).isFalse();
        changed=new Contract(5,4,"FIXED_TERM","EXPIRED",start,end.minusDays(1),null);
        assertThat(service.equivalent(7,9,start,row(3,"ACTIVE"),changed)).isFalse();
        verifyNoInteractions(jdbc);
    }
    @Test void outsideHistoricalIntervalAndNullSourcesAreStale() {
        assertThat(service.equivalent(7,9,end.plusDays(1),row(3,"ACTIVE"),row(4,"EXPIRED"))).isFalse();
        assertThat(service.equivalent(7,9,start.minusDays(1),row(3,"ACTIVE"),row(3,"ACTIVE"))).isFalse();
        assertThat(service.equivalent(7,9,end,null,row(4,"EXPIRED"))).isFalse();
        verifyNoInteractions(jdbc);
    }
    @Test void overflowAndDifferentIdentityNeverQualify() {
        assertThat(PayrollContractEquivalence.naturalCandidate(row(Long.MAX_VALUE,"ACTIVE"),row(Long.MIN_VALUE,"EXPIRED"))).isFalse();
        assertThat(PayrollContractEquivalence.naturalCandidate(row(3,"ACTIVE"),new Contract(6,4,"FIXED_TERM","EXPIRED",start,end,null))).isFalse();
    }
}
