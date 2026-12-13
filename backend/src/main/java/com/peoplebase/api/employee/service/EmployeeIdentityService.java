package com.peoplebase.api.employee.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import com.peoplebase.api.organization.entity.OrganizationSettings;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.text.Normalizer;
import java.time.Instant;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class EmployeeIdentityService {

    private final EntityManager entityManager;
    private final EmployeeRepository employees;
    private final Validator validator;

    public LocalDate businessDate(Instant time) {
        return dateAt(settingsAt(time), time);
    }

    /** Caller owns the command transaction; recheck the clock after waiting for the Settings lock. */
    public BusinessDateContext lockBusinessDate(Clock clock) {
        OrganizationSettings settings = settingsAt(clock.instant());
        entityManager.refresh(settings, LockModeType.PESSIMISTIC_READ);
        Instant checkedAt = clock.instant();
        if (settings.getApprovedAt() == null || settings.getApprovedAt().isAfter(checkedAt) || !effectiveAt(settings, checkedAt)
                || !settingsAt(checkedAt).getId().equals(settings.getId())) {
            throw new ConflictException("Cấu hình tổ chức đã đổi hiệu lực. Vui lòng thực hiện lại.");
        }
        return new BusinessDateContext(settings.getId(), settings.getBusinessTimezone(), dateAt(settings, checkedAt), checkedAt);
    }

    public record BusinessDateContext(Long settingsId, String timezone, LocalDate date, Instant checkedAt) {}

    /** Advisory read-only previews must not acquire row locks or confer command authority. */
    public BusinessDateContext businessDateContext(Clock clock) {
        Instant checkedAt = clock.instant();
        OrganizationSettings settings = settingsAt(checkedAt);
        return new BusinessDateContext(settings.getId(), settings.getBusinessTimezone(), dateAt(settings, checkedAt), checkedAt);
    }

    public SettingsDateContext settingsAtDate(LocalDate date, Clock clock) {
        OrganizationSettings settings = settingsForDate(date, clock.instant());
        return new SettingsDateContext(settings.getId(), settings.getBusinessTimezone());
    }

    /** Pin the approved revision for a source DATE, which may differ from today's revision. */
    public SettingsDateContext lockSettingsAt(LocalDate date, Clock clock) {
        OrganizationSettings settings = settingsForDate(date, clock.instant());
        entityManager.refresh(settings, LockModeType.PESSIMISTIC_READ);
        Instant checkedAt = clock.instant();
        if (settings.getApprovedAt() == null || settings.getApprovedAt().isAfter(checkedAt)
                || date.isBefore(settings.getEffectiveFrom())
                || (settings.getEffectiveTo() != null && !date.isBefore(settings.getEffectiveTo()))
                || !settingsForDate(date, checkedAt).getId().equals(settings.getId())) {
            throw new ConflictException("Cấu hình cho ngày nguồn đã đổi hiệu lực. Vui lòng thực hiện lại.");
        }
        return new SettingsDateContext(settings.getId(), settings.getBusinessTimezone());
    }

    public record SettingsDateContext(Long settingsId, String timezone) {}

    public OrganizationSettings settingsForDate(LocalDate date, Instant approvedBy) {
        return entityManager.createQuery("""
                select s from OrganizationSettings s where s.approvedAt <= :time
                    and s.effectiveFrom <= :date and (s.effectiveTo is null or s.effectiveTo > :date)
                """, OrganizationSettings.class).setParameter("time", approvedBy).setParameter("date", date)
                .getResultList().stream().findFirst()
                .orElseThrow(() -> new BusinessRuleException("Chưa có Settings được phê duyệt cho ngày nguồn."));
    }

    public LocalDate authorizationDate(Instant time) {
        return time.atZone(authorizationZone(time)).toLocalDate();
    }

    public Instant authorizationDayStart(LocalDate date, Instant referenceTime) {
        return date.atStartOfDay(authorizationZone(referenceTime)).toInstant();
    }

    private ZoneId authorizationZone(Instant time) {
        return effectiveSettings(time).map(settings -> ZoneId.of(settings.getBusinessTimezone())).orElse(ZoneOffset.UTC);
    }

    public void assignIdentity(Employee employee, Instant time) {
        if (employee.getId() != null || employee.getEmployeeCode() != null || employee.getCompanyEmail() != null) {
            throw new ConflictException("Employee identity is already assigned.");
        }
        OrganizationSettings settings = settingsAt(time);
        // Serialize same-name allocation across requests using the effective settings revision.
        entityManager.refresh(settings, LockModeType.PESSIMISTIC_WRITE);
        if (!effectiveAt(settings, time)) {
            throw new BusinessRuleException("Cấu hình tổ chức đã thay đổi. Vui lòng thực hiện lại.");
        }

        var policy = namingPolicy(settings);
        allocate(employee, policy.prefix(), policy.digits(), policy.pattern(), policy.domain());
    }

    public record NamingPolicy(String prefix, int digits, String pattern, String domain) {}

    /** Pin the allocation date to the approved revision even after waiting for a concurrent allocator. */
    public BusinessDateContext assignAtCreation(Employee employee, Clock clock) {
        Instant started = clock.instant();
        OrganizationSettings selected = settingsAt(started);
        assignIdentity(employee, started);
        Instant checked = clock.instant();
        if (!selected.getId().equals(settingsAt(checked).getId())) {
            throw new ConflictException("Cấu hình tổ chức đã đổi hiệu lực. Vui lòng thực hiện lại.");
        }
        return new BusinessDateContext(selected.getId(), selected.getBusinessTimezone(), dateAt(selected, checked), checked);
    }

    /** Use the same contract when saving Settings and consuming an approved revision. */
    public NamingPolicy namingPolicy(OrganizationSettings settings) {
        Map<String, Object> codeFormat = settings.getEmployeeCodeFormat();
        Map<String, Object> emailRule = settings.getEmailNamingRule();
        String domain = settings.getEmailDomain();
        if (codeFormat == null || !(codeFormat.get("prefix") instanceof String prefix)
                || !prefix.matches("[A-Z0-9_-]*") || !(codeFormat.get("minimumDigits") instanceof Integer digits)
                || digits < 1 || digits > 19 || prefix.length() + digits > 30
                || emailRule == null || !(emailRule.get("pattern") instanceof String pattern)
                || !pattern.matches("FIRST_DOT_LAST|LAST_DOT_FIRST") || domain == null) {
            throw new BusinessRuleException("Cần cấu hình sinh mã và email công ty hợp lệ đã được phê duyệt.");
        }

        String normalized = domain.strip().toLowerCase(Locale.ROOT);
        if (normalized.length() > 98 || !normalized.matches("[a-z0-9.-]+")
                || java.util.Arrays.stream(normalized.split("\\.", -1))
                    .anyMatch(label -> label.isEmpty() || label.length() > 63 || label.startsWith("-") || label.endsWith("-"))
                || !validator.validateValue(Employee.class, "companyEmail", "a.b@" + normalized).isEmpty()) {
            throw new BusinessRuleException("Invalid company email domain.");
        }
        return new NamingPolicy(prefix, digits, pattern, normalized);
    }

    private void allocate(Employee employee, String prefix, int digits, String pattern, String emailDomain) {
        long sequence;
        try {
            sequence = employees.nextEmployeeCode();
        } catch (org.springframework.dao.DataAccessException failure) {
            if (failure.getMostSpecificCause() instanceof java.sql.SQLException sql && "2200H".equals(sql.getSQLState()))
                throw new ConflictException("Dãy số mã nhân viên đã hết.");
            throw failure;
        }
        String code = prefix + String.format(Locale.ROOT, "%0" + digits + "d", sequence);
        if (code.length() > 30) {
            throw new BusinessRuleException("Dãy số hiện tại vượt độ dài cấu hình mã nhân viên.");
        }

        String first = emailPart(employee.getFirstName());
        String last = emailPart(employee.getLastName());
        if (first.isEmpty() || last.isEmpty()) {
            throw new BusinessRuleException("Tên nhân viên không phù hợp với quy tắc tạo email đang cấu hình.");
        }
        String local = pattern.equals("FIRST_DOT_LAST") ? first + "." + last : last + "." + first;
        // The validated domain leaves at least one character in the account username.
        int localLimit = Math.min(64, 99 - emailDomain.length());
        local = shorten(local, localLimit);
        String email = local + "@" + emailDomain;
        if (employees.existsByCompanyEmail(email)) {
            String suffix = "+" + sequence;
            if (suffix.length() >= localLimit) {
                throw new BusinessRuleException("Tên miền công ty không còn đủ chỗ cho hậu tố email.");
            }
            email = shorten(local, localLimit - suffix.length()) + suffix + "@" + emailDomain;
            if (employees.existsByCompanyEmail(email)) {
                throw new ConflictException("Email công ty đã được cấp. Vui lòng thử lại.");
            }
        }
        if (!validator.validateValue(Employee.class, "companyEmail", email).isEmpty()) {
            throw new BusinessRuleException("Cấu hình tổ chức không sinh được email công ty hợp lệ.");
        }
        employee.setEmployeeCode(code);
        employee.setCompanyEmail(email);
    }

    public OrganizationSettings settingsAt(Instant time) {
        return effectiveSettings(time)
                .orElseThrow(() -> new BusinessRuleException("Chưa có cấu hình tổ chức được phê duyệt và có hiệu lực."));
    }

    private java.util.Optional<OrganizationSettings> effectiveSettings(Instant time) {
        return entityManager.createQuery("""
                select s from OrganizationSettings s
                where s.approvedAt <= :time order by s.effectiveFrom desc
                """, OrganizationSettings.class).setParameter("time", time).getResultList().stream()
                .filter(s -> effectiveAt(s, time)).findFirst();
    }

    private boolean effectiveAt(OrganizationSettings settings, Instant time) {
        LocalDate date = dateAt(settings, time);
        return !settings.getEffectiveFrom().isAfter(date)
                && (settings.getEffectiveTo() == null || settings.getEffectiveTo().isAfter(date));
    }

    private LocalDate dateAt(OrganizationSettings settings, Instant time) {
        return time.atZone(ZoneId.of(settings.getBusinessTimezone())).toLocalDate();
    }

    private String emailPart(String value) {
        if (value == null) return "";
        return Normalizer.normalize(value.toLowerCase(Locale.ROOT).replace('đ', 'd'), Normalizer.Form.NFD)
                .replaceAll("[^a-z0-9]", "");
    }

    private String shorten(String value, int limit) {
        return value.substring(0, Math.min(value.length(), limit)).replaceFirst("\\.$", "");
    }
}
