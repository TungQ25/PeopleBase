package com.peoplebase.api.payroll.repository;

import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PayrollContractStore {
    private final JdbcTemplate jdbc;

    public record Contract(long id, long version, String type, String status, LocalDate start,
                           LocalDate originalEnd, LocalDate terminationDate) {
        public boolean covers(LocalDate date) {
            var last = terminationDate == null ? originalEnd : terminationDate;
            return !date.isBefore(start) && (last == null || !date.isAfter(last));
        }
    }

    // V6 makes all three labor types primary and excludes overlap across finalized versions.
    public List<Contract> intersecting(long period, long employee) {
        return jdbc.query("""
                select c.id,c.version,c.contract_type,c.status,c.start_date,c.end_date,c.termination_date
                from payroll_periods p join contracts c on c.effective_period && p.period_span
                where p.id=? and c.employee_id=? and c.effective_period is not null
                  and c.contract_type in ('PROBATION','FIXED_TERM','INDEFINITE_TERM')
                  and c.status in ('PENDING_EFFECTIVE','ACTIVE','EXPIRED','TERMINATED')
                order by c.start_date,c.id
                """, (rs, n) -> new Contract(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4),
                rs.getObject(5, LocalDate.class), rs.getObject(6, LocalDate.class),
                rs.getObject(7, LocalDate.class)), period, employee);
    }
}
