package com.peoplebase.api.attendance.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** V7 persistence facts; SQL owns generated ranges and composite/temporal integrity. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "attendance_policy_versions")
public class AttendancePolicyVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "revision_no", nullable = false)
    private Integer revisionNo;

    @Column(name = "missing_cutoff_days", nullable = false)
    private Short missingCutoffDays;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "approved_by_id", nullable = false)
    private Long approvedById;

    @Column(name = "approved_at", nullable = false)
    private Instant approvedAt;
}
