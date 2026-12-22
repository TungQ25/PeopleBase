package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendancePolicyDtos.*;
import com.peoplebase.api.attendance.entity.AttendancePolicyVersion;
import com.peoplebase.api.attendance.repository.AttendancePolicyVersionRepository;
import com.peoplebase.api.attendance.repository.CycleRepairSourceRepository;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import com.peoplebase.api.common.util.TextNormalizer;
import com.peoplebase.api.employee.service.EmployeeIdentityService;

import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import lombok.RequiredArgsConstructor;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
@Validated
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AttendancePolicyService {
    public static final String MANAGE = "attendance.manage_policy";
    public static final String PROTECTED = "attendance.manage_policy_protected";
    private final AttendancePolicyVersionRepository policies;
    private final CycleRepairSourceRepository usage;
    private final UserAccountRepository accounts;
    private final AuthorizationService authorization;
    private final EmployeeIdentityService businessTime;
    private final Clock clock;
    private final JdbcTemplate jdbc;
    private final EntityManager em;

    public List<PolicyResponse> list(LocalDate effectiveOn, String username) {
        access(username);
        if (effectiveOn != null) finite(effectiveOn);
        return policies.findAllByOrderByRevisionNoAsc().stream()
                .filter(
                        p ->
                                effectiveOn == null
                                        || !effectiveOn.isBefore(p.getEffectiveFrom())
                                                && (p.getEffectiveTo() == null
                                                        || effectiveOn.isBefore(
                                                                p.getEffectiveTo())))
                .map(this::response)
                .toList();
    }

    public PolicyResponse get(Long id, String username) {
        access(username);
        return response(policy(id));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PolicyResponse create(@NotNull @Valid PolicyWriteRequest request, String username) {
        var actor = lockAuthority(username);
        validate(request);
        if (!policies.findAllByOrderByRevisionNoAsc().isEmpty())
            throw new ConflictException(
                    "Đã có Attendance Policy; hãy tạo revision từ phiên bản mới nhất.");
        return write(null, request, username, actor);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PolicyResponse revise(
            Long expectedId, @NotNull @Valid PolicyWriteRequest request, String username) {
        var actor = lockAuthority(username);
        validate(request);
        var previous = policy(expectedId);
        var all = policies.findAllByOrderByRevisionNoAsc();
        if (!all.getLast().getId().equals(expectedId)) throw stale();
        if (!request.effectiveFrom().isAfter(previous.getEffectiveFrom()))
            throw new BusinessRuleException("Revision mới phải bắt đầu sau phiên bản cuối.");
        if (previous.getRevisionNo() == Integer.MAX_VALUE)
            throw new ConflictException("Đã hết số revision Attendance Policy.");
        return write(previous, request, username, actor);
    }

    private PolicyResponse write(
            AttendancePolicyVersion previous,
            PolicyWriteRequest request,
            String username,
            Access actor) {
        var business = businessTime.lockBusinessDate(clock);
        // Bootstrap can establish historical configuration, with the actual approval time.
        // Changing an existing policy is prospective; historical correction is a separate flow.
        if (previous != null && !request.effectiveFrom().isAfter(business.date()))
            throw new BusinessRuleException(
                    "Đổi Attendance Policy chỉ nhận ngày tương lai; lịch sử cần correction phù"
                            + " hợp.");
        var settings = businessTime.lockSettingsAt(request.effectiveFrom(), clock);
        LocalDate impactTo = request.effectiveTo();
        if (previous != null && (previous.getEffectiveTo() == null || impactTo == null))
            impactTo = null;
        else if (previous != null && previous.getEffectiveTo().isAfter(impactTo))
            impactTo = previous.getEffectiveTo();
        requireProtected(actor, request.effectiveFrom(), impactTo);
        guardUsage(request.effectiveFrom(), impactTo);
        var beforeWrite = businessTime.lockBusinessDate(clock);
        if (!beforeWrite.settingsId().equals(business.settingsId())
                || !beforeWrite.date().equals(business.date())) throw stale();
        actor = access(username);
        requireProtected(actor, request.effectiveFrom(), impactTo);
        if (previous != null && !request.effectiveFrom().isAfter(beforeWrite.date())) throw stale();

        Map<String, String> before = previous == null ? null : facts(previous);
        if (previous != null
                && (previous.getEffectiveTo() == null
                        || previous.getEffectiveTo().isAfter(request.effectiveFrom()))) {
            previous.setEffectiveTo(request.effectiveFrom());
            em.flush();
        }
        var next = new AttendancePolicyVersion();
        next.setRevisionNo(previous == null ? 1 : previous.getRevisionNo() + 1);
        next.setMissingCutoffDays(request.missingCutoffDays());
        next.setEffectiveFrom(request.effectiveFrom());
        next.setEffectiveTo(request.effectiveTo());
        next.setApprovedById(actor.accountId());
        next.setApprovedAt(beforeWrite.checkedAt().truncatedTo(ChronoUnit.MICROS));
        policies.saveAndFlush(next);

        var after = new LinkedHashMap<>(facts(next));
        after.put("settingsId", settings.settingsId().toString());
        after.put("businessDate", beforeWrite.date().toString());
        after.put("businessTimezone", beforeWrite.timezone());
        if (previous != null) after.put("previousPolicyId", previous.getId().toString());
        var account = em.getReference(UserAccount.class, actor.accountId());
        var audit = new AuditLog();
        audit.setActor(account);
        audit.setActorUsername(account.getUsername());
        audit.setEntityType("AttendancePolicyVersion");
        audit.setEntityId(next.getId());
        audit.setAction(
                previous == null ? "ATTENDANCE_POLICY_CREATED" : "ATTENDANCE_POLICY_REVISED");
        audit.setReason(TextNormalizer.required(request.reason()));
        if (before != null) audit.setBeforeData(new AuditData(1, before));
        audit.setAfterData(new AuditData(1, after));
        audit.setOccurredAt(LocalDateTime.ofInstant(next.getApprovedAt(), ZoneOffset.UTC));
        em.persist(audit);
        em.flush();
        return response(next);
    }

    private Access access(String username) {
        var actor = authorization.access(username);
        authorization.requireOrganization(actor, MANAGE);
        return actor;
    }

    private Access lockAuthority(String username) {
        // Existing Auth/schedule writers use the same owner -> actor lock order.
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var actor = access(username);
        accounts.lockById(actor.accountId()).orElseThrow(AuthorizationService::denied);
        return access(username);
    }

    private void requireProtected(Access actor, LocalDate from, LocalDate to) {
        var dates = new TreeSet<LocalDate>();
        dates.add(from);
        dates.add(actor.date());
        dates.addAll(
                jdbc.queryForList(
                        """
select distinct d from (
    select effective_from d from employee_assignments union select effective_to from employee_assignments
    union select effective_from from manager_assignments union select effective_to from manager_assignments
    union select actual_join_date from employees union select termination_date+1 from employees
) boundaries where d > cast(? as date) and (cast(? as date) is null or d < cast(? as date)) order by d
""",
                        LocalDate.class,
                        from,
                        to,
                        to));
        for (LocalDate date : dates)
            for (Long target : authorization.protectedEmployees(date))
                if (!authorization.canEmployee(actor, MANAGE, PROTECTED, target, date))
                    throw AuthorizationService.denied();
    }

    private void guardUsage(LocalDate from, LocalDate to) {
        boolean used =
                Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                """
select exists(select 1 from attendance_results where work_date >= cast(? as date)
    and (cast(? as date) is null or work_date < cast(? as date)))
or exists(select 1 from attendance_calculation_runs where work_date >= cast(? as date)
    and (cast(? as date) is null or work_date < cast(? as date)))
or exists(select 1 from schedule_source_reconciliations where work_date >= cast(? as date)
    and (cast(? as date) is null or work_date < cast(? as date)))
or exists(select 1 from missing_attendance_requests m join scheduled_shifts s on s.id=m.scheduled_shift_id
    where s.work_date >= cast(? as date) and (cast(? as date) is null or s.work_date < cast(? as date)))
or exists(select 1 from attendance_periods p join attendance_period_versions v on v.period_id=p.id
    where v.sealed and p.period_span && daterange(cast(? as date),cast(? as date),'[)'))
""",
                                Boolean.class,
                                from,
                                to,
                                to,
                                from,
                                to,
                                to,
                                from,
                                to,
                                to,
                                from,
                                to,
                                to,
                                from,
                                to));
        if (used || usage.hasLockedPayroll(from, to))
            throw new ConflictException(
                    "Phạm vi đã có consumer Attendance/Missing hoặc đã khóa/chốt; cần"
                            + " correction/reopen phù hợp.");
    }

    private AttendancePolicyVersion policy(Long id) {
        return policies.findById(id)
                .orElseThrow(
                        () -> new ResourceNotFoundException("Không tìm thấy Attendance Policy."));
    }

    private void validate(PolicyWriteRequest request) {
        finite(request.effectiveFrom());
        if (request.effectiveTo() != null) {
            finite(request.effectiveTo());
            if (!request.effectiveTo().isAfter(request.effectiveFrom()))
                throw new BusinessRuleException(
                        "effectiveTo phải sau effectiveFrom (khoảng nửa mở).");
        }
    }

    private void finite(LocalDate date) {
        if (date.getYear() < 1 || date.getYear() > 9999)
            throw new BusinessRuleException("Ngày hiệu lực phải nằm trong năm 0001–9999.");
    }

    private PolicyResponse response(AttendancePolicyVersion p) {
        return new PolicyResponse(
                p.getId(),
                p.getRevisionNo(),
                p.getMissingCutoffDays(),
                p.getEffectiveFrom(),
                p.getEffectiveTo(),
                p.getApprovedById(),
                p.getApprovedAt());
    }

    private Map<String, String> facts(AttendancePolicyVersion p) {
        return Map.of(
                "policyId",
                p.getId().toString(),
                "revisionNo",
                p.getRevisionNo().toString(),
                "missingCutoffDays",
                p.getMissingCutoffDays().toString(),
                "effectiveFrom",
                p.getEffectiveFrom().toString(),
                "effectiveTo",
                Objects.toString(p.getEffectiveTo(), ""),
                "approvedById",
                p.getApprovedById().toString(),
                "approvedAt",
                p.getApprovedAt().toString());
    }

    private ConflictException stale() {
        return new ConflictException(
                "Phiên bản hoặc ngày nghiệp vụ đã thay đổi. Vui lòng tải lại và thực hiện lại.");
    }
}
