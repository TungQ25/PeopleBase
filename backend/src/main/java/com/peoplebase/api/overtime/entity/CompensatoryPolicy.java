package com.peoplebase.api.overtime.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import java.time.LocalDate;
import java.time.Instant;
import java.math.BigDecimal;
import com.peoplebase.api.overtime.enums.*;

/** V9 persistence inputs. SQL owns ranges, generated values and stored confirmation/source pointers. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "compensatory_policies")
public class CompensatoryPolicy {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "code", nullable = false, length = 50)
    private String code;

    @Column(name = "revision_no", nullable = false)
    private Integer revisionNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "day_context", nullable = false, length = 25)
    private OvertimeDayContext dayContext;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "credit_minutes_per_ot_minute", nullable = false, columnDefinition = "numeric")
    private BigDecimal creditMinutesPerOtMinute;

    @Column(name = "approved_by_id", nullable = false)
    private Long approvedById;

    @Column(name = "approved_at", nullable = false)
    private Instant approvedAt;

    @Column(name = "evidence_asset_id", nullable = false)
    private Long evidenceAssetId;
}
