package com.peoplebase.api.attendance.entity;

import com.peoplebase.api.attendance.enums.*;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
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
@Table(name = "scheduled_shifts")
public class ScheduledShift {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "work_date", nullable = false)
    private LocalDate workDate;

    @Column(name = "weekday", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Short weekday;

    @Enumerated(EnumType.STRING)
    @Column(name = "slot", nullable = false, length = 20)
    private AttendanceSlot slot;

    @Column(name = "revision_no", nullable = false)
    private Integer revisionNo;

    @Column(name = "previous_revision_no", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Integer previousRevisionNo;

    @Column(name = "schedule_assignment_id", nullable = false)
    private Long scheduleAssignmentId;

    @Column(name = "schedule_id", nullable = false)
    private Long scheduleId;

    @Column(name = "shift_id", nullable = false)
    private Long shiftId;

    @Column(name = "shift_revision_id", nullable = false)
    private Long shiftRevisionId;

    @Column(name = "organization_settings_id", nullable = false)
    private Long organizationSettingsId;

    @Column(name = "business_timezone", nullable = false, length = 80)
    private String businessTimezone;

    @Column(name = "calendar_day_id")
    private Long calendarDayId;

    @Column(name = "is_holiday", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Boolean isHoliday;

    @Column(name = "created_by_id", nullable = false)
    private Long createdById;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "created_at", nullable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Instant createdAt;
}
