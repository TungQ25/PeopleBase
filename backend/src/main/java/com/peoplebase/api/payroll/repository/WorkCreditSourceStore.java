package com.peoplebase.api.payroll.repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class WorkCreditSourceStore {
    private final NamedParameterJdbcTemplate jdbc;

    public record Attendance(long resultId, String slot, long revisionId, Long scheduledShiftId,
                             String presence, String completion, String coveringReason,
                             Instant checkIn, Instant checkOut, BigDecimal normalSeconds,
                             BigDecimal lateSeconds, BigDecimal earlySeconds,
                             boolean lateViolation, boolean earlyViolation, Long acceptedIssueId) {}

    public record Row(LocalDate date, long versionId, Long assignmentId, Long correctionId,
                      long settingsId, long inclusionId, Attendance attendance) {}

    // Version IDs come from AttendancePayrollSource.inspect in the same read snapshot.
    public List<Row> results(long employee, LocalDate from, LocalDate to, Set<Long> versions) {
        if (versions.isEmpty()) return List.of();
        return jdbc.query("""
                select d.work_date,d.period_version_id,d.assignment_id,d.correction_id,d.settings_id,d.inclusion_id,
                       r.*,i.id accepted_issue
                from attendance_finalized_days d
                left join lateral (
                    select id,slot,shift_revision_id,scheduled_shift_id,presence,completion,covering_reason,
                           effective_check_in,effective_check_out,normal_working_seconds,late_seconds,
                           early_leave_seconds,late_violation,early_leave_violation
                    from attendance_calculation_results where run_id=d.base_run_id
                    union all
                    select id,slot,shift_revision_id,null,presence,completion,covering_reason,
                           effective_check_in,effective_check_out,normal_working_seconds,late_seconds,
                           early_leave_seconds,late_violation,early_leave_violation
                    from schedule_source_reconciliation_results where run_id=d.corrected_run_id
                ) r on true
                left join attendance_issues i on i.employee_id=d.employee_id and i.code='INCOMPLETE'
                    and i.state='RESOLVED' and i.resolution='ACCEPT_AS_INCOMPLETE'
                    and ((i.calculation_run_id=d.base_run_id and i.calculation_result_id=r.id)
                      or (i.source_reconciliation_run_id=d.corrected_run_id and i.source_reconciliation_result_id=r.id))
                where d.employee_id=:employee and d.work_date>=:start and d.work_date<:end
                    and d.period_version_id in (:versions)
                order by d.work_date,r.slot
                """, Map.of("employee", employee, "start", from, "end", to, "versions", versions), (rs, n) -> {
            var in = rs.getTimestamp("effective_check_in");
            var out = rs.getTimestamp("effective_check_out");
            var result = rs.getObject("id") == null ? null : new Attendance(rs.getLong("id"), rs.getString("slot"),
                    rs.getLong("shift_revision_id"), rs.getObject("scheduled_shift_id", Long.class),
                    rs.getString("presence"), rs.getString("completion"), rs.getString("covering_reason"),
                    in == null ? null : in.toInstant(), out == null ? null : out.toInstant(),
                    rs.getBigDecimal("normal_working_seconds"), rs.getBigDecimal("late_seconds"),
                    rs.getBigDecimal("early_leave_seconds"), rs.getBoolean("late_violation"),
                    rs.getBoolean("early_leave_violation"), rs.getObject("accepted_issue", Long.class));
            return new Row(rs.getObject("work_date", LocalDate.class), rs.getLong("period_version_id"),
                    rs.getObject("assignment_id", Long.class), rs.getObject("correction_id", Long.class),
                    rs.getLong("settings_id"), rs.getLong("inclusion_id"), result);
        });
    }

    public record Leave(LocalDate date, String slot, long requestId, String type, long originalShiftId,
                        long scheduledShiftId, long revision, Long decisionId, Long reserve, Long consume) {}

    public List<Leave> approved(long employee, LocalDate from, LocalDate to) {
        // Preserve approved but ineffective rows as conflicts. The Leave ledger enforces
        // request duration and settlement at commit. Entry numbers are scoped to employee.
        return jdbc.query("""
                select l.work_date,l.slot,l.request_id,l.leave_type_code,l.original_shift_id,l.scheduled_shift_id,
                       l.correction_revision,e.decision_id,b.reserve,b.consume
                from leave_workflow_slots l
                left join leave_effective_slots e using (employee_id,request_id,original_shift_id,scheduled_shift_id)
                left join lateral (
                    select max(entry_no) filter(where entry_kind='RESERVE') reserve,
                           max(entry_no) filter(where entry_kind='CONSUME') consume
                    from compensatory_leave_ledger
                    where employee_id=l.employee_id and leave_request_id=l.request_id
                    having count(*)=2
                ) b on l.leave_type_code='COMPENSATORY_LEAVE'
                where l.employee_id=:employee and l.work_date>=:start and l.work_date<:end and l.status='APPROVED'
                order by l.work_date,l.slot,l.request_id
                """, Map.of("employee", employee, "start", from, "end", to),
                (rs, n) -> new Leave(rs.getObject(1, LocalDate.class), rs.getString(2), rs.getLong(3),
                        rs.getString(4), rs.getLong(5), rs.getLong(6), rs.getLong(7),
                        rs.getObject(8, Long.class), rs.getObject(9, Long.class), rs.getObject(10, Long.class)));
    }
}
