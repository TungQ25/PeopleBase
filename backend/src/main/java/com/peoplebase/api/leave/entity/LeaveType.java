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
@Table(name = "leave_types")
public class LeaveType {
    @Id
    @Column(name = "code", length = 30)
    private String code;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "description", length = 2000)
    private String description;

    @Column(name = "balance_tracking", insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private Boolean balanceTracking;

    @Enumerated(EnumType.STRING)
    @Column(name = "balance_unit", length = 10, insertable = false, updatable = false)
    @Setter(AccessLevel.NONE)
    private BalanceUnit balanceUnit;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private Status status;

    public enum BalanceUnit { DAY, MINUTE }

    public enum Status { ACTIVE, INACTIVE }
}
