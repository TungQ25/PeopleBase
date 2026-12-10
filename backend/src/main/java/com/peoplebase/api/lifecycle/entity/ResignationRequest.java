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

/** V5 payload. Workflow owns identity, reason, audit and optimistic version. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "resignation_requests")
public class ResignationRequest {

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

    @Column(name = "proposed_last_working_date", nullable = false)
    private LocalDate proposedLastWorkingDate;

    @Column(name = "approved_last_working_date")
    private LocalDate approvedLastWorkingDate;

    @Column(name = "effective_date", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private LocalDate effectiveDate;

    @Column(name = "contract_basis_confirmed_by_id")
    private Long contractBasisConfirmedById;

    @Column(name = "reconciliation_completed_at")
    private Instant reconciliationCompletedAt;
}
