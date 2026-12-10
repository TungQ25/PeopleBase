package com.peoplebase.api.attendance.entity;

import com.peoplebase.api.attendance.enums.*;
import com.peoplebase.api.workflow.entity.WorkflowRequest;
import com.peoplebase.api.workflow.enums.WorkflowRequestType;
import jakarta.persistence.*;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** V7 persistence facts; SQL owns generated ranges and composite/temporal integrity. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "missing_attendance_requests")
public class MissingAttendanceRequest {

    @Id
    @Column(name = "request_id")
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "request_id", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private WorkflowRequest workflowRequest;

    @Enumerated(EnumType.STRING)
    @Column(name = "request_type", length = 40, insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private WorkflowRequestType requestType;

    @Column(name = "target_employee_id", nullable = false)
    private Long targetEmployeeId;

    @Column(name = "scheduled_shift_id", nullable = false)
    private Long scheduledShiftId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 10)
    private AttendanceEventType eventType;

    @Column(name = "proposed_event_at", nullable = false)
    private Instant proposedEventAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "intake_source", nullable = false, length = 15)
    private IntakeSource intakeSource;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    public enum IntakeSource { SELF_SERVICE, HR_ON_BEHALF }
}
