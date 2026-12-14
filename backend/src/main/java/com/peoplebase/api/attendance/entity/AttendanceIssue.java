package com.peoplebase.api.attendance.entity;

import com.peoplebase.api.workflow.enums.WorkflowRequestType;
import jakarta.persistence.*;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;

/** Attendance issue and its original source references, including V29 and V32 runs. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "attendance_issues")
public class AttendanceIssue {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "period_id")
    private Long periodId;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "scheduled_shift_id")
    private Long scheduledShiftId;

    @Column(name = "log_id")
    private Long logId;

    @Column(name = "result_id")
    private Long resultId;

    @Column(name = "calculation_run_id", updatable = false)
    private Long calculationRunId;

    @Column(name = "calculation_result_id", updatable = false)
    private Long calculationResultId;

    @Column(name = "source_reconciliation_run_id", updatable = false)
    private Long sourceReconciliationRunId;

    @Column(name = "source_reconciliation_result_id", updatable = false)
    private Long sourceReconciliationResultId;

    @Column(name = "missing_request_id")
    private Long missingRequestId;

    @Column(name = "schedule_assignment_id")
    private Long scheduleAssignmentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "code", nullable = false, length = 45)
    private Code code;

    @Column(name = "blocking", nullable = false)
    private Boolean blocking;

    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = 10)
    private State state;

    @Column(name = "details", nullable = false, length = 2000)
    private String details;

    @Enumerated(EnumType.STRING)
    @Column(name = "resolution", length = 40)
    private Resolution resolution;

    @Column(name = "resolution_reason", length = 2000)
    private String resolutionReason;

    @Column(name = "resolved_by_id")
    private Long resolvedById;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "evidence_asset_id")
    private Long evidenceAssetId;

    @Column(name = "created_by_id", nullable = false)
    private Long createdById;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "created_at", nullable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Instant createdAt;

    @Column(name = "leave_request_id")
    private Long leaveRequestId;

    @Column(name = "leave_conflict_match_id")
    private Long leaveConflictMatchId;

    @Enumerated(EnumType.STRING)
    @Column(name = "leave_source_type", length = 40, insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private WorkflowRequestType leaveSourceType;

    @Column(name = "overtime_match_id")
    private Long overtimeMatchId;

    @Column(name = "overtime_match_status", length = 24, insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private String overtimeMatchStatus;

    public enum State { OPEN, RESOLVED }

    public enum Code { INCOMPLETE, PENDING_MISSING_ATTENDANCE, LEAVE_ATTENDANCE_CONFLICT, UNMATCHED, UNSCHEDULED_ATTENDANCE, ATTENDANCE_CYCLE_CONFIGURATION_ISSUE, PENDING_CORRECTION, ATTENDANCE_CALCULATION_PENDING }

    public enum Resolution { ATTENDANCE_CORRECTION, ACKNOWLEDGED_NO_ACTION, ACCEPT_AS_INCOMPLETE, SOURCE_RESOLVED, MATCHED_TO_OVERTIME }
}
