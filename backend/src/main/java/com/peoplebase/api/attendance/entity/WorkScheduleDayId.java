package com.peoplebase.api.attendance.entity;

import com.peoplebase.api.attendance.enums.AttendanceSlot;
import jakarta.persistence.*;
import java.io.Serializable;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
@Embeddable
public class WorkScheduleDayId implements Serializable {
    @Column(name = "schedule_id", nullable = false)
    private Long scheduleId;

    @Column(name = "weekday", nullable = false)
    private Short weekday;

    @Enumerated(EnumType.STRING)
    @Column(name = "slot", nullable = false, length = 20)
    private AttendanceSlot slot;
}
