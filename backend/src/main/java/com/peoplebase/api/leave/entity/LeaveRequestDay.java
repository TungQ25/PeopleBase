package com.peoplebase.api.leave.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;

/** V8 persistence facts; SQL owns generated values, temporal lineage and operational HOLDs. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "leave_request_days")
public class LeaveRequestDay {
    @EmbeddedId
    private LeaveRequestDayId id;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "scheduled_shift_id", nullable = false)
    private Long scheduledShiftId;

    @Column(name = "require_working_shift", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Boolean requireWorkingShift;

    @Column(name = "blocks_overlap", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Boolean blocksOverlap;
}
