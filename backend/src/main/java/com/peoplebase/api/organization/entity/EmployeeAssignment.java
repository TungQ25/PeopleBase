package com.peoplebase.api.organization.entity;

import com.peoplebase.api.common.entity.VersionedEntity;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.organization.enums.ReportingProfile;
import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "employee_assignments",
        indexes = {@Index(name = "idx_employee_assignments_employee_id", columnList = "employee_id")})
public class EmployeeAssignment extends VersionedEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "department_id")
    private Department department;

    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "team_id", nullable = true)
    private Team team;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "position_id", nullable = false)
    private Position position;

    @Enumerated(EnumType.STRING)
    @Column(name = "management_level", nullable = false, length = 30)
    private ManagementLevel managementLevel;

    @Enumerated(EnumType.STRING)
    @Column(name = "reporting_profile", length = 30)
    private ReportingProfile reportingProfile;

    @Column(name = "observed_at", nullable = false)
    private Instant observedAt;

    @Column(nullable = false, length = 40)
    private String provenance;

    @Column(name = "personnel_action_id")
    private Long personnelActionId;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to", nullable = true)
    private LocalDate effectiveTo;

    @Column(name = "source_request_id")
    private Long sourceRequestId;

    @Column(name = "reason", nullable = false, length = 2000)
    private String reason;
}
