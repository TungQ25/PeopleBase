package com.peoplebase.api.payroll.service;

import com.peoplebase.api.payroll.repository.PayrollContractStore.Contract;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.time.LocalDate;
import tools.jackson.databind.json.JsonMapper;

/** Only the single DB-proven natural expiration step can supplement exact source equality. */
@Component
@RequiredArgsConstructor
public class PayrollContractEquivalence {
    private final JdbcTemplate jdbc;
    private static final JsonMapper JSON=JsonMapper.builder().build();

    public boolean equivalent(long snapshot,long employee,LocalDate day,Contract frozen,Contract current) {
        if (frozen==null || current==null || day==null || !frozen.covers(day) || !current.covers(day)) return false;
        if (frozen.equals(current)) return true;
        if (!naturalCandidate(frozen,current)) return false;
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select payroll_contract_source_equivalent(?,?,?,cast(? as jsonb))",Boolean.class,
                snapshot,employee,day,JSON.writeValueAsString(frozen)));
    }

    static boolean naturalCandidate(Contract a,Contract b) {
        return a!=null && b!=null && a.id()==b.id() && a.version()>=0 && a.version()<Long.MAX_VALUE
                && b.version()==a.version()+1 && "ACTIVE".equals(a.status()) && "EXPIRED".equals(b.status())
                && a.originalEnd()!=null && a.terminationDate()==null && b.terminationDate()==null
                && java.util.Objects.equals(a.type(),b.type()) && java.util.Objects.equals(a.start(),b.start())
                && java.util.Objects.equals(a.originalEnd(),b.originalEnd());
    }
}
