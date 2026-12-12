package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.AttendanceIssue;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface AttendanceExceptionRepository extends Repository<AttendanceIssue, Long> {
    @Query(value = """
            select id from attendance_issues where id=:id and employee_id=:employee for update
            """, nativeQuery = true)
    Optional<Long> lockIssue(@Param("employee") long employee, @Param("id") long id);

    @Query(value = """
            select work_date from attendance_manual_revision_required_days(:log,:day,:day) order by work_date
            """, nativeQuery = true)
    List<LocalDate> affectedDays(@Param("log") long log, @Param("day") LocalDate day);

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
            select work_date as "workDate", run_id as "runId", result_id as "resultId",
                   log_id as "logId", source_type as "sourceType", code
            from reviewable_attendance_issues where issue_id=:id and employee_id=:employee
            """, nativeQuery = true)
    Optional<Source> currentCalculationIssue(@Param("employee") long employee, @Param("id") long id);
}
