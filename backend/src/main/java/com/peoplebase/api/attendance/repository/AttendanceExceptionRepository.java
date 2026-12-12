package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.AttendanceIssue;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface AttendanceExceptionRepository extends Repository<AttendanceIssue, Long> {
    @Query(value = """
            select id from attendance_issues where id=:id and employee_id=:employee for update
            """, nativeQuery = true)
    Optional<Long> lockIssue(@Param("employee") long employee, @Param("id") long id);

    interface Source {
        LocalDate getWorkDate();
        Long getRunId();
        Long getResultId();
        Long getLogId();
        String getSourceType();
        String getCode();
    }

    // Read in a separate statement after waiting for the lock. Never substitute a newer run.
    @Query(value = """
            select r.work_date as "workDate", r.id as "runId", i.calculation_result_id as "resultId",
                   i.log_id as "logId", 'BASE' as "sourceType", i.code as "code"
            from attendance_issues i
            join current_attendance_calculations r on r.id=i.calculation_run_id and r.employee_id=i.employee_id
            left join attendance_calculation_results v on v.id=i.calculation_result_id and v.run_id=r.id
            left join attendance_calculation_matches m on m.log_id=i.log_id and m.run_id=r.id
            where i.id=:id and i.employee_id=:employee and i.state='OPEN'
              and i.source_reconciliation_run_id is null and i.source_reconciliation_result_id is null
              and ((i.code='INCOMPLETE' and v.presence='INCOMPLETE' and i.log_id is null)
                or (i.code in ('UNMATCHED','UNSCHEDULED_ATTENDANCE') and m.status=i.code
                    and i.calculation_result_id is null))
            union all
            select r.work_date, r.id, i.source_reconciliation_result_id, i.log_id, 'CORRECTED', i.code
            from attendance_issues i
            join current_schedule_source_reconciliations r
              on r.id=i.source_reconciliation_run_id and r.employee_id=i.employee_id
            left join schedule_source_reconciliation_results v
              on v.id=i.source_reconciliation_result_id and v.run_id=r.id
            left join schedule_source_reconciliation_matches m on m.log_id=i.log_id and m.run_id=r.id
            where i.id=:id and i.employee_id=:employee and i.state='OPEN'
              and i.calculation_run_id is null and i.calculation_result_id is null
              and ((i.code='INCOMPLETE' and v.presence='INCOMPLETE' and i.log_id is null)
                or (i.code in ('UNMATCHED','UNSCHEDULED_ATTENDANCE') and m.status=i.code
                    and i.source_reconciliation_result_id is null))
            """, nativeQuery = true)
    Optional<Source> currentCalculationIssue(@Param("employee") long employee, @Param("id") long id);
}
