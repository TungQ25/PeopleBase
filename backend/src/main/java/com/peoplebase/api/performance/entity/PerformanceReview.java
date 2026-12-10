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
@Table(name = "performance_reviews")
public class PerformanceReview {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "cycle_id", nullable = false)
    private Long cycleId;

    @Column(name = "current_version_no")
    private Integer currentVersionNo;

    @Column(name = "created_by_id", nullable = false)
    private Long createdById;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "created_at", nullable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Instant createdAt;
}
