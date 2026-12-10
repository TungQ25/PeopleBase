package com.peoplebase.api.leave.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import java.time.LocalDate;
import com.peoplebase.api.workflow.enums.WorkflowRequestType;
import com.peoplebase.api.workflow.entity.WorkflowRequest;

/** V8 persistence facts; SQL owns generated values, temporal lineage and operational HOLDs. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "leave_requests")
public class LeaveRequest {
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

    @Column(name = "leave_type_code", nullable = false, length = 30)
    private String leaveTypeCode;

    @Column(name = "registration_settings_id")
    private Long registrationSettingsId;

    @Column(name = "registration_timezone", length = 80)
    private String registrationTimezone;

    @Column(name = "policy_assignment_id")
    private Long policyAssignmentId;

    @Column(name = "policy_id")
    private Long policyId;

    @Column(name = "policy_basis_date")
    private LocalDate policyBasisDate;
}
