package com.peoplebase.api.overtime.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import java.time.LocalDate;
import java.time.LocalTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import com.peoplebase.api.overtime.enums.*;

/** V9 persistence inputs. SQL owns ranges, generated values and stored confirmation/source pointers. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "overtime_request_details")
public class OvertimeRequestDetail {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "request_id", nullable = false)
    private Long requestId;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "work_date", nullable = false)
    private LocalDate workDate;

    @Column(name = "detail_no", nullable = false)
    private Integer detailNo;

    @Column(name = "policy_id", nullable = false)
    private Long policyId;

    @Column(name = "max_details", nullable = false)
    private Integer maxDetails;

    @Enumerated(EnumType.STRING)
    @Column(name = "compensation_type", nullable = false, length = 20)
    private OvertimeCompensationType compensationType;

    @Column(name = "compensatory_policy_id")
    private Long compensatoryPolicyId;

    @Column(name = "schedule_assignment_id", nullable = false)
    private Long scheduleAssignmentId;

    @Column(name = "schedule_id", nullable = false)
    private Long scheduleId;

    @Enumerated(EnumType.STRING)
    @Column(name = "day_context", nullable = false, length = 25)
    private OvertimeDayContext dayContext;

    @Column(name = "holiday_calendar_day_id")
    private Long holidayCalendarDayId;

    @Column(name = "window_id", nullable = false)
    private Long windowId;

    @Column(name = "window_start", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_TIME)
    private LocalTime windowStart;

    @Column(name = "window_end", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_TIME)
    private LocalTime windowEnd;

    @Column(name = "settings_id", nullable = false)
    private Long settingsId;

    @Column(name = "business_timezone", nullable = false, length = 80)
    private String businessTimezone;

    @Column(name = "requested_start", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_TIME)
    private LocalTime requestedStart;

    @Column(name = "requested_end", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_TIME)
    private LocalTime requestedEnd;

    @Column(name = "approved_start")
    @JdbcTypeCode(SqlTypes.LOCAL_TIME)
    private LocalTime approvedStart;

    @Column(name = "approved_end")
    @JdbcTypeCode(SqlTypes.LOCAL_TIME)
    private LocalTime approvedEnd;

    @Column(name = "approval_request_id", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Long approvalRequestId;

    @Column(name = "blocks_overlap", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Boolean blocksOverlap;

    @Enumerated(EnumType.STRING)
    @Column(name = "confirmation_status", length = 24, insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private ConfirmationStatus confirmationStatus;

    @Column(name = "last_confirmation_no", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Integer lastConfirmationNo;

    @Column(name = "current_confirmation_no", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Integer currentConfirmationNo;

    @Column(name = "source_revision", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Long sourceRevision;

    public enum ConfirmationStatus { PENDING_CONFIRMATION, CONFIRMED, CONFIRMED_NO_OVERTIME, OVERDUE_CONFIRMATION, CONFIRMATION_EXCEPTION }
}
