package com.peoplebase.api.leave.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import com.peoplebase.api.workflow.enums.WorkflowRequestType;
import com.peoplebase.api.workflow.entity.WorkflowRequest;

/** V8 persistence facts; SQL owns generated values, temporal lineage and operational HOLDs. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "leave_cancellation_requests")
public class LeaveCancellationRequest {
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

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "original_leave_request_id", nullable = false)
    private Long originalLeaveRequestId;

    @Enumerated(EnumType.STRING)
    @Column(name = "original_request_type", length = 40, insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private WorkflowRequestType originalRequestType;

    @Column(name = "blocks_cancellation", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Boolean blocksCancellation;
}
