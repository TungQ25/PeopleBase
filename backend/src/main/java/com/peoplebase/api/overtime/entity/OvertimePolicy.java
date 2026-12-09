package com.peoplebase.api.overtime.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import java.time.LocalDate;
import java.time.Instant;

/** V9 persistence inputs. SQL owns ranges, generated values and stored confirmation/source pointers. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "overtime_policies")
public class OvertimePolicy {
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

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "backdate_days", nullable = false)
    private Integer backdateDays;

    @Column(name = "confirmation_deadline_minutes", nullable = false)
    private Integer confirmationDeadlineMinutes;

    @Column(name = "max_details", nullable = false)
    private Integer maxDetails;

    @Column(name = "min_detail_minutes")
    private Integer minDetailMinutes;

    @Column(name = "normal_day_limit_minutes", nullable = false)
    private Integer normalDayLimitMinutes;

    @Column(name = "scheduled_day_off_limit_minutes", nullable = false)
    private Integer scheduledDayOffLimitMinutes;

    @Column(name = "holiday_limit_minutes", nullable = false)
    private Integer holidayLimitMinutes;

    @Column(name = "week_limit_minutes", nullable = false)
    private Integer weekLimitMinutes;

    @Column(name = "attendance_cycle_limit_minutes", nullable = false)
    private Integer attendanceCycleLimitMinutes;

    @Column(name = "calendar_month_limit_minutes", nullable = false)
    private Integer calendarMonthLimitMinutes;

    @Column(name = "year_limit_minutes", nullable = false)
    private Integer yearLimitMinutes;

    @Column(name = "limit_evidence_asset_id")
    private Long limitEvidenceAssetId;

    @Column(name = "approved_by_id", nullable = false)
    private Long approvedById;

    @Column(name = "approved_at", nullable = false)
    private Instant approvedAt;
}
