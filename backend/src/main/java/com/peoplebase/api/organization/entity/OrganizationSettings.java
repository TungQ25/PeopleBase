package com.peoplebase.api.organization.entity;

import jakarta.persistence.*;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

@Entity
@Table(name = "organization_settings")
@Getter
public class OrganizationSettings {

    @Id
    private Long id;

    @Column(name = "business_timezone", nullable = false, length = 80)
    private String businessTimezone;

    @Column(name = "email_domain", length = 150)
    private String emailDomain;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "email_naming_rule")
    private Map<String, Object> emailNamingRule;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "employee_code_format")
    private Map<String, Object> employeeCodeFormat;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "approved_at")
    private Instant approvedAt;
}
