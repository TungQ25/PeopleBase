package com.peoplebase.api.lifecycle.entity;

import com.peoplebase.api.workflow.entity.WorkflowRequest;
import com.peoplebase.api.workflow.enums.WorkflowRequestType;
import com.peoplebase.api.organization.enums.ManagementLevel;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** V5 plan pins the complete source assignment tuple; PostgreSQL enforces composite FKs. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "personnel_change_requests")
public class PersonnelChangeRequest {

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

    @Column(name = "from_assignment_id", nullable = false)
    private Long fromAssignmentId;

    @Column(name = "old_department_id", nullable = false)
    private Long oldDepartmentId;

    @Column(name = "old_team_id", nullable = false)
    private Long oldTeamId;

    @Column(name = "old_position_id", nullable = false)
    private Long oldPositionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "old_management_level", nullable = false, length = 30)
    private ManagementLevel oldManagementLevel;

    @Column(name = "proposed_effective_date", nullable = false)
    private LocalDate proposedEffectiveDate;

    /** Required cyclic reference: persist plan and actions in the same transaction. */
    @Column(name = "primary_action_id", nullable = false)
    private Long primaryActionId;

    /** Read navigation; explicit persistence preserves the deferred primary-action cycle. */
    @OneToMany(mappedBy = "request")
    @OrderBy("sequenceNo ASC")
    @Setter(AccessLevel.NONE)
    private List<PersonnelChangeAction> actions = new ArrayList<>();
}
