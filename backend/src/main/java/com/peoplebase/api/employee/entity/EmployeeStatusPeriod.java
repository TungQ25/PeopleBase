package com.peoplebase.api.employee.entity;

import com.peoplebase.api.employee.enums.EmployeePeriodStatus;
import jakarta.persistence.*;

import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "employee_status_periods")
public class EmployeeStatusPeriod {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false)
    private Employee employee;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private EmployeePeriodStatus status;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "source_request_id")
    private Long sourceRequestId;

    @Column(name = "actor_username", nullable = false, length = 100)
    private String actorUsername;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;

    protected EmployeeStatusPeriod() {
    }

    public EmployeeStatusPeriod(Employee employee, LocalDate effectiveFrom, String actorUsername, Instant recordedAt) {
        this.employee = employee;
        this.status = EmployeePeriodStatus.ACTIVE;
        this.effectiveFrom = effectiveFrom;
        this.actorUsername = actorUsername;
        this.recordedAt = recordedAt;
    }
}
