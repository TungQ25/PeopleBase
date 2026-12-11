package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendanceCycleDtos.InclusionResponse;
import com.peoplebase.api.attendance.dto.CycleConfigurationRepairDtos.*;
import com.peoplebase.api.attendance.dto.CycleCoverageDtos.*;
import com.peoplebase.api.attendance.entity.*;
import com.peoplebase.api.attendance.repository.*;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import com.peoplebase.api.common.util.TextNormalizer;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.employee.service.EmployeeIdentityService.BusinessDateContext;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;

/** Adds a gap's coverage without closing existing memberships or changing issue history. */
@Service
@Validated
@RequiredArgsConstructor
public class CycleCoverageService {
    public static final String CONFIGURE = "attendance.configure_cycle_coverage";
    public static final String PROTECTED = "attendance.configure_cycle_coverage_protected";
    private final CycleRepairSourceRepository sources;
    private final WorkScheduleRepository schedules;
    private final AttendanceCycleRepository cycles;
    private final AttendanceCycleScheduleRepository inclusions;
    private final ScheduleAssignmentEmployeeLock employeeLock;
    private final AttendanceCycleScheduleLock scheduleLock;
    private final CycleConfigurationRepairService configuration;
    private final UserAccountRepository accounts;
    private final AuthorizationService authorization;
    private final EmployeeIdentityService businessTime;
    private final Clock clock;
    private final EntityManager em;

    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ,
            propagation = Propagation.REQUIRES_NEW)
    public CoveragePreview preview(@NotNull @Valid CoverageRequest request, String username) {
        validate(request);
        return analyze(request, access(username), false).preview();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CoverageResponse configure(@NotNull @Valid CoverageRequest request, String username) {
        validate(request);
        if (request.reason() == null || request.reason().isBlank())
            throw new BusinessRuleException("Cần Reason để cấu hình coverage Cycle.");
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var access = access(username);
        accounts.lockById(access.accountId()).orElseThrow(AuthorizationService::denied);
        schedules
                .findById(request.scheduleId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy Work Schedule."));
        var before = impacts(request);
        authorize(access(username), before);
        if (before.isEmpty())
            throw new ConflictException(
                    "Không có assignment giao khoảng; dùng command khởi tạo Cycle cho lịch chưa gán"
                            + " trong khoảng này.");
        var employees =
                before.stream().map(AffectedAssignment::employeeId).distinct().sorted().toList();
        employeeLock.lockAll(employees);
        for (String table :
                List.of("employee_assignments", "manager_assignments", "employee_status_periods"))
            em.createNativeQuery(
                            "select id from "
                                    + table
                                    + " where "
                                    + (table.equals("manager_assignments")
                                            ? "manager_id"
                                            : "employee_id")
                                    + " in (:ids) order by id for share",
                            Long.class)
                    .setParameter("ids", employees)
                    .getResultList();
        scheduleLock.lockAll(List.of(request.scheduleId()));
        for (var row : before) lock("employee_schedule_assignments", row.assignmentId());
        if (request.cycleId() != null) lock("attendance_cycles", request.cycleId());
        for (var row : sources.coverage(request.scheduleId(), request.from(), request.to()))
            lock("attendance_cycle_schedules", row.getId());
        em.clear();
        if (!before.equals(impacts(request))) throw stale();
        Decision decision = analyze(request, access(username), true);
        var settings = configuration.settings(request.from(), request.to(), true);
        var checked = businessTime.lockBusinessDate(clock);
        if (!settings.equals(decision.preview().sourceSettings())
                || !checked.settingsId().equals(decision.business().settingsId())
                || !checked.date().equals(decision.business().date())) throw stale();
        // Settings locks may have waited; reread usage, membership and Period facts in RC.
        var afterWait = analyze(request, access(username), true);
        if (!decision.preview().equals(afterWait.preview()) || !before.equals(impacts(request)))
            throw stale();
        decision = afterWait;
        authorize(access(username), decision.preview().affectedAssignments());
        configuration.requireUnstarted(
                request.scheduleId(), request.from(), checked, settings.getFirst().timezone());
        AttendanceCycle cycle = decision.cycle();
        if (cycle == null) {
            var input = request.newCycle();
            cycle = new AttendanceCycle();
            cycle.setCode(TextNormalizer.code(input.code()));
            cycle.setRevisionNo(1);
            cycle.setStartDay(input.startDay());
            cycle.setEndDay(input.endDay());
            cycle.setEndMonthOffset(input.endMonthOffset());
            cycle.setEffectiveFrom(request.from());
            cycle.setEffectiveTo(request.to());
            cycle.setOrganizationSettingsId(settings.getFirst().settingsId());
            cycle.setBusinessTimezone(settings.getFirst().timezone());
            cycle.setCreatedById(access.accountId());
            cycles.save(cycle);
        }
        AttendanceCycleSchedule row = new AttendanceCycleSchedule();
        row.setCycleId(cycle.getId());
        row.setScheduleId(request.scheduleId());
        row.setEffectiveFrom(request.from());
        row.setEffectiveTo(request.to());
        inclusions.save(row);
        var inclusion =
                new InclusionResponse(
                        row.getId(),
                        row.getScheduleId(),
                        row.getEffectiveFrom(),
                        row.getEffectiveTo());
        UserAccount actor = em.getReference(UserAccount.class, access.accountId());
        AuditLog audit = new AuditLog();
        audit.setActor(actor);
        audit.setActorUsername(actor.getUsername());
        audit.setAction("ATTENDANCE_CYCLE_COVERAGE_CONFIGURED");
        audit.setEntityType("AttendanceCycleSchedule");
        audit.setEntityId(row.getId());
        audit.setReason(TextNormalizer.required(request.reason()));
        audit.setOccurredAt(LocalDateTime.ofInstant(checked.checkedAt(), ZoneOffset.UTC));
        audit.setAfterData(
                new AuditData(
                        1,
                        Map.of(
                                "scheduleId",
                                request.scheduleId().toString(),
                                "cycleId",
                                cycle.getId().toString(),
                                "inclusionId",
                                row.getId().toString(),
                                "from",
                                request.from().toString(),
                                "to",
                                request.to().toString(),
                                "createdCycle",
                                Boolean.toString(decision.cycle() == null),
                                "affectedAssignments",
                                before.toString(),
                                "sourceSettings",
                                settings.toString(),
                                "clockSettingsId",
                                checked.settingsId().toString(),
                                "checkedAt",
                                checked.checkedAt().toString())));
        em.persist(audit);
        em.flush();
        return new CoverageResponse(decision.preview(), cycle.getId(), inclusion);
    }

    private Decision analyze(
            CoverageRequest request, AuthorizationService.Access access, boolean locking) {
        var affected = impacts(request);
        authorize(access, affected);
        var schedule =
                schedules
                        .findById(request.scheduleId())
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy Work Schedule."));
        if (locking) em.refresh(schedule);
        if (affected.isEmpty())
            throw new ConflictException(
                    "Không có assignment giao khoảng; dùng command khởi tạo Cycle cho lịch chưa gán"
                            + " trong khoảng này.");
        var business =
                locking
                        ? businessTime.lockBusinessDate(clock)
                        : businessTime.businessDateContext(clock);
        if (request.from().isBefore(business.date()))
            throw new BusinessRuleException("Không backdate cấu hình coverage thông thường.");
        if (schedule.getAvailableFrom() != null
                && request.from().isBefore(schedule.getAvailableFrom()))
            throw new BusinessRuleException("Khoảng coverage trước ngày hiệu lực revision lịch.");
        if (!sources.coverage(request.scheduleId(), request.from(), request.to()).isEmpty())
            throw new ConflictException(
                    "Khoảng đã có Cycle coverage; không extend, đóng hoặc thay membership đang"
                            + " có.");
        AttendanceCycle cycle =
                request.cycleId() == null
                        ? null
                        : cycles.findById(request.cycleId())
                                .orElseThrow(
                                        () ->
                                                new ResourceNotFoundException(
                                                        "Không tìm thấy Cycle được chọn."));
        if (cycle != null) {
            if (locking) em.refresh(cycle);
            if (request.from().isBefore(cycle.getEffectiveFrom())
                    || (cycle.getEffectiveTo() != null
                            && request.to().isAfter(cycle.getEffectiveTo())))
                throw new BusinessRuleException("Coverage phải nằm trong khoảng Cycle.");
            if (sources.hasPeriod(cycle.getId(), request.from(), request.to()))
                throw new ConflictException("Cycle đã có Attendance Period giao khoảng.");
        } else if (cycles.existsByCode(TextNormalizer.code(request.newCycle().code())))
            throw new ConflictException("Code Cycle đã tồn tại; chọn Cycle hiện hữu.");
        for (var impact : affected)
            if (sources.hasUnpublishedPlan(
                    impact.employeeId(), impact.effectiveFrom(), impact.effectiveTo()))
                throw new ConflictException(
                        "Nguồn Lifecycle/Personnel Change chưa publish đầy đủ.");
        var employees =
                affected.stream().map(AffectedAssignment::employeeId).distinct().sorted().toList();
        if (sources.hasUsage(request.scheduleId(), employees, request.from(), request.to())
                || sources.hasLockedPayroll(request.from(), request.to()))
            throw new ConflictException(
                    "Khoảng coverage đã có nguồn sử dụng hoặc Payroll khóa; cần correction.");
        var settings = configuration.settings(request.from(), request.to(), locking);
        configuration.requireUnstarted(
                request.scheduleId(), request.from(), business, settings.getFirst().timezone());
        ZoneId cycleZone =
                ZoneId.of(
                        cycle == null
                                ? settings.getFirst().timezone()
                                : cycle.getBusinessTimezone());
        for (var slice : settings) {
            Instant first =
                    slice.effectiveFrom().atStartOfDay(ZoneId.of(slice.timezone())).toInstant();
            Instant otherFirst = slice.effectiveFrom().atStartOfDay(cycleZone).toInstant();
            Instant last =
                    slice.effectiveTo().atStartOfDay(ZoneId.of(slice.timezone())).toInstant();
            Instant otherLast = slice.effectiveTo().atStartOfDay(cycleZone).toInstant();
            if (sources.hasEvidence(
                    employees,
                    first.isBefore(otherFirst) ? first : otherFirst,
                    last.isAfter(otherLast) ? last : otherLast))
                throw new ConflictException("Khoảng coverage đã có raw/revised evidence.");
        }
        return new Decision(
                new CoveragePreview(
                        request.scheduleId(),
                        request.from(),
                        request.to(),
                        request.cycleId(),
                        request.newCycle(),
                        cycle == null,
                        affected,
                        settings),
                cycle,
                business);
    }

    private List<AffectedAssignment> impacts(CoverageRequest request) {
        return sources.impacts(request.scheduleId(), request.from(), request.to()).stream()
                .map(
                        r ->
                                new AffectedAssignment(
                                        r.getAssignmentId(),
                                        r.getEmployeeId(),
                                        r.getEffectiveFrom().isBefore(request.from())
                                                ? request.from()
                                                : r.getEffectiveFrom(),
                                        r.getEffectiveTo() == null
                                                        || r.getEffectiveTo().isAfter(request.to())
                                                ? request.to()
                                                : r.getEffectiveTo()))
                .toList();
    }

    private AuthorizationService.Access access(String username) {
        var access = authorization.access(username);
        authorization.requireOrganization(access, AttendanceCycleService.MANAGE_CYCLE);
        authorization.requireOrganization(access, CONFIGURE);
        return access;
    }

    private void authorize(AuthorizationService.Access access, List<AffectedAssignment> impacts) {
        for (var impact : impacts) {
            SortedSet<LocalDate> dates =
                    new TreeSet<>(
                            sources.authorityDates(
                                    impact.employeeId(),
                                    impact.effectiveFrom(),
                                    impact.effectiveTo()));
            dates.add(impact.effectiveFrom());
            dates.add(impact.effectiveTo().minusDays(1));
            for (var date : dates)
                if (!authorization.canEmployee(
                        access, CONFIGURE, PROTECTED, impact.employeeId(), date))
                    throw AuthorizationService.denied();
        }
    }

    private void validate(CoverageRequest request) {
        if (request.from().getYear() < 1
                || request.to().getYear() > 9999
                || request.from().getYear() > 9999
                || request.to().getYear() < 1
                || !request.to().isAfter(request.from()))
            throw new BusinessRuleException("Khoảng coverage phải hữu hạn, from < to (nửa mở).");
        if ((request.cycleId() == null) == (request.newCycle() == null))
            throw new BusinessRuleException("Chọn đúng một Cycle hoặc cấu hình Cycle mới.");
        if (request.newCycle() != null
                && (TextNormalizer.code(request.newCycle().code()).length() > 50
                        || (request.newCycle().endMonthOffset() == 0
                                && request.newCycle().endDay() != null
                                && request.newCycle().endDay() < request.newCycle().startDay())))
            throw new BusinessRuleException("Code hoặc marker Cycle không hợp lệ.");
    }

    private void lock(String table, Long id) {
        if (em.createNativeQuery("select id from " + table + " where id=:id for share", Long.class)
                .setParameter("id", id)
                .getResultList()
                .isEmpty()) throw new ResourceNotFoundException("Không tìm thấy nguồn coverage.");
    }

    private static ConflictException stale() {
        return new ConflictException(
                "Nguồn hoặc tập ảnh hưởng đã thay đổi. Vui lòng thực hiện lại.");
    }

    private record Decision(
            CoveragePreview preview, AttendanceCycle cycle, BusinessDateContext business) {}
}
