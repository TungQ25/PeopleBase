package com.peoplebase.api.overtime.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import java.time.LocalTime;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.math.BigDecimal;
import com.peoplebase.api.overtime.enums.*;

/** V9 persistence inputs. SQL owns ranges, generated values and stored confirmation/source pointers. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "overtime_windows")
public class OvertimeWindow {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Setter(AccessLevel.NONE)
    private Long id;

    @Column(name = "policy_id", nullable = false)
    private Long policyId;

    @Column(name = "schedule_id", nullable = false)
    private Long scheduleId;

    @Enumerated(EnumType.STRING)
    @Column(name = "day_context", nullable = false, length = 25)
    private OvertimeDayContext dayContext;

    @Enumerated(EnumType.STRING)
    @Column(name = "compensation_type", nullable = false, length = 20)
    private OvertimeCompensationType compensationType;

    @Column(name = "start_time", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_TIME)
    private LocalTime startTime;

    @Column(name = "end_time", nullable = false)
    @JdbcTypeCode(SqlTypes.LOCAL_TIME)
    private LocalTime endTime;

    @Column(name = "paid_multiplier", columnDefinition = "numeric")
    private BigDecimal paidMultiplier;

    @Column(name = "compensatory_policy_id")
    private Long compensatoryPolicyId;
}
