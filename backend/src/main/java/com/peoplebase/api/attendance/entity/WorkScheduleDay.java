package com.peoplebase.api.attendance.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** One immutable configured half-day; absent rows represent off-time. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "work_schedule_days")
public class WorkScheduleDay {
    @EmbeddedId
    private WorkScheduleDayId id;

    @Column(name = "shift_id", nullable = false)
    private Long shiftId;
}
