package com.peoplebase.api.attendance.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;

/** V7 persistence facts; SQL owns generated ranges and composite/temporal integrity. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "shift_revisions")
public class ShiftRevision {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "shift_id", nullable = false)
    private Long shiftId;

    @Column(name = "revision_no", nullable = false)
    private Integer revisionNo;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalTime endTime;

    @Column(name = "checkin_from", nullable = false)
    private LocalTime checkinFrom;

    @Column(name = "checkin_to", nullable = false)
    private LocalTime checkinTo;

    @Column(name = "checkout_from", nullable = false)
    private LocalTime checkoutFrom;

    @Column(name = "checkout_to", nullable = false)
    private LocalTime checkoutTo;

    @Column(name = "late_grace_minutes", nullable = false)
    private Short lateGraceMinutes;

    @Column(name = "early_grace_minutes", nullable = false)
    private Short earlyGraceMinutes;

    @Column(name = "created_by_id", nullable = false)
    private Long createdById;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "created_at", nullable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Instant createdAt;
}
