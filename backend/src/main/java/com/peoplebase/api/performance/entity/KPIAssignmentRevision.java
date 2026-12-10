package com.peoplebase.api.performance.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import java.time.Instant;
import java.time.LocalDate;
import java.math.BigDecimal;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;
import com.peoplebase.api.performance.enums.*;

/** V10 persistence; SQL owns generated values and source integrity. Business revisions are not optimistic versions. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "kpi_assignment_revisions")
public class KPIAssignmentRevision {
    @EmbeddedId
    private KPIAssignmentRevisionId id;

    @Column(name = "previous_revision_no", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Integer previousRevisionNo;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "cycle_id", nullable = false)
    private Long cycleId;

    @Column(name = "kpi_code", nullable = false, length = 50)
    private String kpiCode;

    @Column(name = "scoring_policy_id", nullable = false)
    private Long scoringPolicyId;

    @Column(name = "rating_policy_id", nullable = false)
    private Long ratingPolicyId;

    @Column(name = "cycle_start", nullable = false)
    private LocalDate cycleStart;

    @Column(name = "cycle_end", nullable = false)
    private LocalDate cycleEnd;

    @Column(name = "definition_id", nullable = false)
    private Long definitionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "measurement_unit", nullable = false, length = 20)
    private KPIMeasurementUnit measurementUnit;

    @Enumerated(EnumType.STRING)
    @Column(name = "scoring_method", nullable = false, length = 20)
    private KPIScoringMethod scoringMethod;

    @Column(name = "target_value", columnDefinition = "numeric")
    private BigDecimal targetValue;

    @Column(name = "weight_pct", nullable = false, columnDefinition = "numeric")
    private BigDecimal weightPct;

    @Column(name = "effective_date", nullable = false)
    private LocalDate effectiveDate;

    @Column(name = "employee_assignment_id")
    private Long employeeAssignmentId;

    @Column(name = "department_id")
    private Long departmentId;

    @Column(name = "team_id")
    private Long teamId;

    @Column(name = "position_id")
    private Long positionId;

    @Column(name = "management_level", length = 30)
    private String managementLevel;

    @Column(name = "reviewer_id")
    private Long reviewerId;

    @Column(name = "context_complete", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Boolean contextComplete;

    @Column(name = "actor_id", nullable = false)
    private Long actorId;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "changed_at", nullable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Instant changedAt;

    @Column(name = "reason", nullable = false, length = 2000)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(name = "system_source", nullable = false, length = 12)
    private KPISystemSource systemSource;
}
