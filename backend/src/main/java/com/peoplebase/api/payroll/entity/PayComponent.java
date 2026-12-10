package com.peoplebase.api.payroll.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;
import org.hibernate.annotations.Formula;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import com.peoplebase.api.payroll.enums.*;

/** V11 core persistence. SQL owns generated values, domain checks and composite source integrity. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "pay_components")
public class PayComponent {
    @Id
    @Column(name = "code", length = 30)
    private String code;

    @Enumerated(EnumType.STRING)
    @Column(name = "direction", nullable = false, length = 10)
    private PayComponentType direction;

    @Enumerated(EnumType.STRING)
    @Column(name = "calculation_method", nullable = false, length = 30)
    private PayCalculationMethod calculationMethod;

    @Column(name = "rate_based", nullable = false)
    private Boolean rateBased;
}
