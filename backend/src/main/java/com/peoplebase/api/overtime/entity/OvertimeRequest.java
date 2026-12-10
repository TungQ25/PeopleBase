package com.peoplebase.api.overtime.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import com.peoplebase.api.overtime.enums.*;
import com.peoplebase.api.workflow.entity.WorkflowRequest;
import com.peoplebase.api.workflow.enums.WorkflowRequestType;

/** V9 persistence inputs. SQL owns ranges, generated values and stored confirmation/source pointers. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "overtime_requests")
public class OvertimeRequest {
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

    @Column(name = "policy_id", nullable = false)
    private Long policyId;

    @Column(name = "max_details", nullable = false)
    private Integer maxDetails;

    @Enumerated(EnumType.STRING)
    @Column(name = "compensation_type", nullable = false, length = 20)
    private OvertimeCompensationType compensationType;

    @Column(name = "first_detail_no", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Integer firstDetailNo;
}
