package com.peoplebase.api.attendance.service;

import org.springframework.jdbc.core.JdbcTemplate;

/** Bound to one new calculation inside the writer's transaction. */
final class AttendanceExceptionTracker {
    private final JdbcTemplate jdbc;
    private final Long employee;
    private final Long actor;
    private final Long run;
    private final Long correction;

    AttendanceExceptionTracker(JdbcTemplate jdbc, Long employee, Long actor, Long run, Long correction) {
        this.jdbc = jdbc;
        this.employee = employee;
        this.actor = actor;
        this.run = run;
        this.correction = correction;
    }

    void match(Long log, String status) {
        if ("UNMATCHED".equals(status) || "UNSCHEDULED_ATTENDANCE".equals(status)) {
            recordIssue(status, log, null, null);
        }
    }

    void result(Long result, String presence, Long scheduledShift) {
        if ("INCOMPLETE".equals(presence)) {
            recordIssue(presence, null, result, scheduledShift);
        }
    }

    private void recordIssue(String code, Long log, Long result, Long shift) {
        // A replacement slot has no physical scheduled_shift. Its result identifies the slot.
        if (correction != null) {
            jdbc.update("""
                    insert into attendance_issues(employee_id,source_reconciliation_run_id,
                        source_reconciliation_result_id,log_id,code,blocking,details,created_by_id)
                    values (?,?,?,?,?,true,?,?) on conflict do nothing
                    """, employee, run, result, log, code,
                    "Source reconciliation=" + run + "; correction=" + correction, actor);
        } else {
            jdbc.update("""
                    insert into attendance_issues(employee_id,calculation_run_id,calculation_result_id,
                        scheduled_shift_id,log_id,code,blocking,details,created_by_id)
                    values (?,?,?,?,?,?,true,?,?) on conflict do nothing
                    """, employee, run, result, shift, log, code, "Attendance calculation=" + run, actor);
        }
    }
}
