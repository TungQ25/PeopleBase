package com.peoplebase.api.leave.entity;

import jakarta.persistence.*;
import java.io.Serializable;
import java.time.LocalDate;
import com.peoplebase.api.attendance.enums.AttendanceSlot;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
@Embeddable
public class LeaveRequestDayId implements Serializable {
    @Column(name = "request_id", nullable = false)
    private Long requestId;

    @Column(name = "work_date", nullable = false)
    private LocalDate workDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "slot", nullable = false, length = 20)
    private AttendanceSlot slot;
}
