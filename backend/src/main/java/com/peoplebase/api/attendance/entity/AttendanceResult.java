package com.peoplebase.api.attendance.entity;

import com.peoplebase.api.attendance.enums.*;
import com.peoplebase.api.workflow.enums.WorkflowRequestType;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;

/** V7 persistence facts; SQL owns generated ranges and composite/temporal integrity. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "attendance_results")
public class AttendanceResult {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "scheduled_shift_id", nullable = false)
    private Long scheduledShiftId;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "work_date", nullable = false)
    private LocalDate workDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "slot", nullable = false, length = 20)
    private AttendanceSlot slot;

    @Column(name = "schedule_id", nullable = false)
    private Long scheduleId;

    @Column(name = "is_holiday", nullable = false)
    private Boolean isHoliday;

    @Column(name = "revision_no", nullable = false)
    private Integer revisionNo;

    @Column(name = "policy_id", nullable = false)
    private Long policyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "requirement", nullable = false, length = 12)
    private Requirement requirement;

    @Enumerated(EnumType.STRING)
    @Column(name = "completion", nullable = false, length = 15)
    private Completion completion;

    @Enumerated(EnumType.STRING)
    @Column(name = "presence", nullable = false, length = 15)
    private Presence presence;

    @Enumerated(EnumType.STRING)
    @Column(name = "covering_reason", length = 25)
    private CoveringReason coveringReason;

    @Column(name = "inactive_status_period_id")
    private Long inactiveStatusPeriodId;

    @Column(name = "expected_inactive_status", length = 30, insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private String expectedInactiveStatus;

    @Column(name = "effective_in_match_id")
    private Long effectiveInMatchId;

    @Column(name = "effective_out_match_id")
    private Long effectiveOutMatchId;

    @Enumerated(EnumType.STRING)
    @Column(name = "in_event_type", length = 10, insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private AttendanceEventType inEventType;

    @Enumerated(EnumType.STRING)
    @Column(name = "out_event_type", length = 10, insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private AttendanceEventType outEventType;

    @Column(name = "effective_check_in")
    private Instant effectiveCheckIn;

    @Column(name = "effective_check_out")
    private Instant effectiveCheckOut;

    @Column(name = "late_minutes", nullable = false)
    private Integer lateMinutes;

    @Column(name = "early_leave_minutes", nullable = false)
    private Integer earlyLeaveMinutes;

    @Column(name = "late_violation", nullable = false)
    private Boolean lateViolation;

    @Column(name = "early_leave_violation", nullable = false)
    private Boolean earlyLeaveViolation;

    @Column(name = "normal_working_minutes")
    private Integer normalWorkingMinutes;

    @Column(name = "calculated_by_id", nullable = false)
    private Long calculatedById;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "calculated_at", nullable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Instant calculatedAt;

    @Column(name = "approved_leave_request_id")
    private Long approvedLeaveRequestId;

    @Enumerated(EnumType.STRING)
    @Column(name = "approved_leave_request_type", length = 40, insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private WorkflowRequestType approvedLeaveRequestType;

    public enum Requirement { REQUIRED, NOT_REQUIRED }

    public enum Completion { COMPLETE, INCOMPLETE, NO_ATTENDANCE }

    public enum Presence { ATTENDED, INCOMPLETE, ABSENT, EXCUSED_LEAVE, NOT_REQUIRED }

    public enum CoveringReason { HOLIDAY, TEMPORARY_INACTIVE, APPROVED_LEAVE }
}
