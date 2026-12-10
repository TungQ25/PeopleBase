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
@Table(name = "performance_cycles")
public class PerformanceCycle {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "code", nullable = false, length = 50)
    private String code;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private LocalDate endDate;

    @Column(name = "cycle_month", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Short cycleMonth;

    @Column(name = "cycle_year", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Integer cycleYear;

    @Column(name = "business_timezone", nullable = false, length = 80)
    private String businessTimezone;

    @Column(name = "assignment_deadline")
    private Instant assignmentDeadline;

    @Column(name = "progress_cutoff")
    private Instant progressCutoff;

    @Column(name = "review_deadline")
    private Instant reviewDeadline;

    @Column(name = "scoring_policy_id", nullable = false)
    private Long scoringPolicyId;

    @Column(name = "rating_policy_id", nullable = false)
    private Long ratingPolicyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 12)
    private PerformanceCycleStatus status;

    @Column(name = "created_by_id", nullable = false)
    private Long createdById;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "created_at", nullable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Instant createdAt;

    @Column(name = "finalized_by_id")
    private Long finalizedById;

    @Column(name = "finalized_at")
    private Instant finalizedAt;
}
