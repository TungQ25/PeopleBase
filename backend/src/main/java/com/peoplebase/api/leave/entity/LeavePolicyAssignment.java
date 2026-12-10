package com.peoplebase.api.leave.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import java.time.Instant;
import java.time.LocalDate;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;

/** V8 persistence facts; SQL owns generated values, temporal lineage and operational HOLDs. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "leave_policy_assignments")
public class LeavePolicyAssignment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "leave_type_code", nullable = false, length = 30)
    private String leaveTypeCode;

    @Column(name = "policy_id", nullable = false)
    private Long policyId;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "assigned_by_id", nullable = false)
    private Long assignedById;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "assigned_at", nullable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Instant assignedAt;

    @Column(name = "reason", nullable = false, length = 2000)
    private String reason;
}
