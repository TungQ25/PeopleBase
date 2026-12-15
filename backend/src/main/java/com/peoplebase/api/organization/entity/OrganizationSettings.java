package com.peoplebase.api.organization.entity;

import jakarta.persistence.*;
import lombok.Getter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Map;

@Entity
@Table(name = "organization_settings")
@Getter
public class OrganizationSettings {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version
    private long version;

    @Column(name = "singleton_key", nullable = false, updatable = false)
    private short singletonKey = 1;

    @Column(nullable = false, updatable = false)
    private int revision;

    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "created_by_id", updatable = false)
    private Long createdById;

    @Column(name = "approved_by_id")
    private Long approvedById;

    // Fixed by V1. No Leave policy controls in the Settings command.
    @Column(name = "max_advance_months", insertable = false, updatable = false)
    private short maxAdvanceMonths;
    @Column(name = "morning_cutoff", insertable = false, updatable = false)
    private LocalTime morningCutoff;
    @Column(name = "afternoon_cutoff", insertable = false, updatable = false)
    private LocalTime afternoonCutoff;
    @Column(name = "day_cutoff", insertable = false, updatable = false)
    private LocalTime dayCutoff;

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

    public static OrganizationSettings draft(int revision, long actorId) {
        var settings = new OrganizationSettings();
        settings.revision = revision;
        settings.createdById = actorId;
        return settings;
    }

    public void configure(LocalDate from, LocalDate to, String timezone, String domain,
                          String pattern, String prefix, int digits) {
        if (approvedAt != null) throw new IllegalStateException("Approved Settings are immutable");
        effectiveFrom = from;
        effectiveTo = to;
        businessTimezone = timezone;
        emailDomain = domain;
        emailNamingRule = Map.of("pattern", pattern);
        employeeCodeFormat = Map.of("prefix", prefix, "minimumDigits", digits);
    }

    public void approve(long actorId, Instant at) {
        if (approvedAt != null) throw new IllegalStateException("Already approved");
        approvedById = actorId;
        approvedAt = at;
    }

    public void closeAt(LocalDate boundary) {
        if (approvedAt == null || effectiveTo != null || !boundary.isAfter(effectiveFrom))
            throw new IllegalStateException("Only an open approved revision can be closed once");
        effectiveTo = boundary;
    }
}
