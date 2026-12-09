package com.peoplebase.api.leave.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import java.time.Instant;
import java.time.LocalDate;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;

/** V8 persistence facts; SQL owns generated values, temporal lineage and operational HOLDs. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "leave_entitlements")
public class LeaveEntitlement {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "leave_type_code", nullable = false, length = 30)
    private String leaveTypeCode;

    @Column(name = "year_start", nullable = false)
    private LocalDate yearStart;

    @Column(name = "next_year_start", nullable = false)
    private LocalDate nextYearStart;

    @Column(name = "created_by_id", nullable = false)
    private Long createdById;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "created_at", nullable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Instant createdAt;
}
