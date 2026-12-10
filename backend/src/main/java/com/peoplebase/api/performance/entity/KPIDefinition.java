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
@Table(name = "kpi_definitions")
public class KPIDefinition {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "code", nullable = false, length = 50)
    private String code;

    @Column(name = "revision_no", nullable = false)
    private Integer revisionNo;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "description", length = 2000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "measurement_unit", nullable = false, length = 20)
    private KPIMeasurementUnit measurementUnit;

    @Enumerated(EnumType.STRING)
    @Column(name = "scoring_method", nullable = false, length = 20)
    private KPIScoringMethod scoringMethod;

    @Enumerated(EnumType.STRING)
    @Column(name = "aggregation_method", nullable = false, length = 22)
    private KPIAggregationMethod aggregationMethod;

    @Column(name = "default_weight_pct", columnDefinition = "numeric")
    private BigDecimal defaultWeightPct;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private KPIDefinitionStatus status;

    @Column(name = "created_by_id", nullable = false)
    private Long createdById;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "created_at", nullable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Instant createdAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "system_source", nullable = false, length = 12)
    private KPISystemSource systemSource;
}
