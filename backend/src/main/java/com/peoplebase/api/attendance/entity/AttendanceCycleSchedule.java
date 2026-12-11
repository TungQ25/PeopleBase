package com.peoplebase.api.attendance.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Initial Cycle membership; SQL owns generated ranges and temporal/exclusion constraints. */
@Entity
@Table(name = "attendance_cycle_schedules")
@Getter
@Setter
@NoArgsConstructor
public class AttendanceCycleSchedule {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "cycle_id", nullable = false)
    private Long cycleId;

    @Column(name = "schedule_id", nullable = false)
    private Long scheduleId;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;
}
