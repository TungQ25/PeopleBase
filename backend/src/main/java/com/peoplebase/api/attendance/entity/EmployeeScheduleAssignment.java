package com.peoplebase.api.attendance.entity;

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
@Table(name = "employee_schedule_assignments")
public class EmployeeScheduleAssignment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "schedule_id", nullable = false)
    private Long scheduleId;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "created_by_id", nullable = false)
    private Long createdById;

    @Column(name = "reason", nullable = false, length = 2000)
    private String reason;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "created_at", nullable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Instant createdAt;
}
