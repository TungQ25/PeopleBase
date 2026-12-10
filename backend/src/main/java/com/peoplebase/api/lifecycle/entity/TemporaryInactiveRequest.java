package com.peoplebase.api.lifecycle.entity;

import com.peoplebase.api.workflow.entity.WorkflowRequest;
import com.peoplebase.api.workflow.enums.WorkflowRequestType;
import java.time.LocalDate;
import java.time.Instant;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** V5 inclusive inactive dates; returnDate is database-owned, available after refresh/load. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "temporary_inactive_requests")
public class TemporaryInactiveRequest {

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

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "actual_end_date")
    private LocalDate actualEndDate;

    @Column(name = "return_date", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private LocalDate returnDate;

    @Column(name = "end_reason", length = 2000)
    private String endReason;

    @Column(name = "ended_by_id")
    private Long endedById;

    @Column(name = "ended_at")
    private Instant endedAt;
}
