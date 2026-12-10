package com.peoplebase.api.performance.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** V10 award identity. Approval publication and generated source constants remain SQL-owned. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "kpi_bonus_awards")
public class KPIBonusAward {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Column(name = "cycle_id", nullable = false)
    private Long cycleId;

    @Column(name = "current_approved_version_no", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Integer currentApprovedVersionNo;

    @Column(name = "component_code", length = 12, insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private String componentCode;

    @Column(name = "approved_status", length = 20, insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private String approvedStatus;
}
