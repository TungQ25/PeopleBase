package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.payroll.dto.PayrollMealScheduleDtos.*;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PayrollMealScheduleStore {
    private final JdbcTemplate jdbc;

    public String employeeType(long employee) {
        return jdbc.queryForObject("select t.code from employees e join employee_types t on t.id=e.employee_type_id where e.id=?",
                String.class,employee);
    }

    public List<Policy> list(long policy) {
        return jdbc.query("""
                select c.id,c.work_credit_policy_id,c.schedule_id,c.full_time,c.decision_asset_id,
                    c.approved_by_id,c.approved_at
                from payroll_meal_schedule_policies c join document_assets a on a.id=c.decision_asset_id
                where c.work_credit_policy_id=? and a.classification='PAYROLL_DECISION' and a.byte_size>0
                    and a.uploaded_by_id=c.approved_by_id and a.uploaded_at<=c.approved_at
                order by c.schedule_id
                """, (rs,n) -> new Policy(rs.getLong(1),rs.getLong(2),rs.getLong(3),rs.getBoolean(4),
                rs.getLong(5),rs.getLong(6),rs.getTimestamp(7).toInstant()), policy);
    }

    public long append(long policy, Register input, long actor, Instant at) {
        return jdbc.queryForObject("""
                insert into payroll_meal_schedule_policies(work_credit_policy_id,schedule_id,full_time,
                    decision_asset_id,approved_by_id,approved_at) values (?,?,?,?,?,?) returning id
                """, Long.class,policy,input.scheduleId(),input.fullTime(),input.decisionAssetId(),actor,Timestamp.from(at));
    }
}
