package com.peoplebase.api.lifecycle.entity;

import com.peoplebase.api.lifecycle.enums.PersonnelChangeActionType;
import com.peoplebase.api.organization.enums.ManagementLevel;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** V5 provenance. Scalar tuples retain all components of the SQL composite FKs. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "personnel_change_actions")
public class PersonnelChangeAction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "request_id", nullable = false)
    private Long requestId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "request_id", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private PersonnelChangeRequest request;

    @Column(name = "target_employee_id", nullable = false)
    private Long targetEmployeeId;

    @Column(name = "sequence_no", nullable = false)
    private Integer sequenceNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "action_type", nullable = false, length = 30)
    private PersonnelChangeActionType actionType;

    @Column(name = "new_department_id")
    private Long newDepartmentId;

    @Column(name = "new_team_id")
    private Long newTeamId;

    @Enumerated(EnumType.STRING)
    @Column(name = "new_management_level", length = 30)
    private ManagementLevel newManagementLevel;

    @Column(name = "old_manager_assignment_id")
    private Long oldManagerAssignmentId;

    @Column(name = "old_manager_department_id")
    private Long oldManagerDepartmentId;

    @Column(name = "old_manager_team_id")
    private Long oldManagerTeamId;

    @Column(name = "manager_department_id")
    private Long managerDepartmentId;

    @Column(name = "manager_team_id")
    private Long managerTeamId;
}
