package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.ScheduleChangeDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleCatalogDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleAssignmentDtos.*;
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
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
public class ScheduleChangeService {
    public static final String MANAGE_PROTECTED = "attendance.manage_schedule_protected";
    private final ScheduleCatalogService catalog;
    private final ScheduleAssignmentService assignmentReader;
    private final ShiftRevisionRepository revisions;
    private final WorkScheduleRepository schedules;
    private final WorkScheduleDayRepository patterns;
    private final EmployeeScheduleAssignmentRepository assignments;
    private final AssignmentIssueRepository issues;
    private final AssignmentSourceRepository used;
    private final SchedulePreviewSourceRepository sources;
    private final CycleRepairSourceRepository repairSources;
    private final ScheduleMutationSourceRepository mutationSources;
    private final ScheduleAssignmentEmployeeLock employeeLock;
    private final AttendanceCycleScheduleLock scheduleLock;
    private final UserAccountRepository accounts;
    private final AuthorizationService authorization;
    private final EmployeeIdentityService businessTime;
    private final Clock clock;
    private final EntityManager em;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ShiftResponse changeShift(
            Long shiftId, @NotNull @Valid ShiftChangeRequest request, String username) {
        var access = authority(username, ScheduleCatalogService.MANAGE_SCHEDULE);
        var definition = request.definition();
        catalog.validateRevision(definition);
        finite(definition.effectiveFrom());
        if (definition.effectiveTo() != null) finite(definition.effectiveTo());
        var before = scheduleIds(shiftId);
        var impacts = impacts(before, definition.effectiveFrom());
        lockTargets(
                impacts,
                username,
                ScheduleCatalogService.MANAGE_SCHEDULE,
                MANAGE_PROTECTED,
                definition.effectiveFrom());
        scheduleLock.lockAll(before);
        if (!before.equals(scheduleIds(shiftId))
                || !impacts.equals(impacts(before, definition.effectiveFrom()))) throw stale();
        if (em.createNativeQuery("select id from shifts where id=:id for update", Long.class)
                .setParameter("id", shiftId)
                .getResultList()
                .isEmpty()) throw new ResourceNotFoundException("Không tìm thấy Shift.");
        em.clear();
        Shift shift = em.find(Shift.class, shiftId);
        if (!shift.getCode().equals(TextNormalizer.code(definition.code()))
                || !shift.getName().equals(TextNormalizer.required(definition.name()))
                || shift.getSlot() != definition.slot())
            throw new BusinessRuleException(
                    "Revision chỉ đổi tham số ca, giữ code/name/slot của Shift.");
        var all = revisions.findByShiftIdOrderByRevisionNoAsc(shiftId);
        if (all.isEmpty()) throw new ConflictException("Shift chưa có revision nguồn.");
        ShiftRevision old = all.getLast();
        if (!old.getId().equals(request.expectedRevisionId())
                || !definition.effectiveFrom().isAfter(old.getEffectiveFrom())
                || (old.getEffectiveTo() != null
                        && definition.effectiveFrom().isAfter(old.getEffectiveTo()))) throw stale();
        var business = businessTime.lockBusinessDate(clock);
        normalDate(definition.effectiveFrom(), business.date());
        var settings = businessTime.lockSettingsAt(definition.effectiveFrom(), clock);
        var firstStart =
                old.getStartTime().isBefore(definition.startTime())
                        ? old.getStartTime()
                        : definition.startTime();
        requireNotStarted(definition.effectiveFrom(), firstStart, settings.timezone());
        guardImpacts(
                impacts,
                before,
                definition.effectiveFrom(),
                username,
                ScheduleCatalogService.MANAGE_SCHEDULE,
                MANAGE_PROTECTED,
                true);
        if ((Boolean)
                em.createNativeQuery(
                                """
select exists(select 1 from scheduled_shifts where shift_id=:id and work_date>=:date)
    or exists(select 1 from schedule_source_correction_slots where shift_id=:id and work_date>=:date)
""",
                                Boolean.class)
                        .setParameter("id", shiftId)
                        .setParameter("date", definition.effectiveFrom())
                        .getSingleResult())
            throw new ConflictException(
                    "Shift đã được ca lưu sử dụng; cần correction giữ source coverage.");
        ShiftRevision next = new ShiftRevision();
        next.setShiftId(shiftId);
        next.setRevisionNo(old.getRevisionNo() + 1);
        next.setEffectiveFrom(definition.effectiveFrom());
        next.setEffectiveTo(definition.effectiveTo());
        next.setStartTime(definition.startTime());
        next.setEndTime(definition.endTime());
        next.setCheckinFrom(definition.checkinFrom());
        next.setCheckinTo(definition.checkinTo());
        next.setCheckoutFrom(definition.checkoutFrom());
        next.setCheckoutTo(definition.checkoutTo());
        next.setLateGraceMinutes(definition.lateGraceMinutes());
        next.setEarlyGraceMinutes(definition.earlyGraceMinutes());
        next.setCreatedById(access.accountId());
        // Validate every pattern containing this reusable Shift, including schedules not assigned
        // yet.
        Map<Long, List<ShiftRevision>> proposed = new HashMap<>();
        for (Long schedule : before) {
            var pattern = patterns.findDays(List.of(schedule));
            for (var p : pattern)
                proposed.computeIfAbsent(
                        p.getShiftId(), revisions::findByShiftIdOrderByRevisionNoAsc);
            var days = pattern.stream()
                    .map(p -> new WorkScheduleDayRequest(
                            p.getId().getWeekday(), p.getId().getSlot(), p.getShiftId()))
                    .toList();
            WorkSchedule version = em.find(WorkSchedule.class, schedule);
            proposed.put(shiftId, List.of(next));
            // New work-hour validation concerns the proposed revision. Prior intervals remain historical.
            ScheduleCatalogService.validateWorkHours(
                    days, proposed, version.getAvailableFrom(),
                    version.getCode() + " · v" + version.getRevisionNo());
            List<ShiftRevision> replacement = new ArrayList<>(all);
            old.setEffectiveTo(definition.effectiveFrom());
            replacement.add(next);
            proposed.put(shiftId, replacement);
            catalog.validateAmbiguity(days, proposed);
        }
        old.setEffectiveTo(definition.effectiveFrom());
        em.flush();
        revisions.save(next);
        recheckBusiness(business, username, ScheduleCatalogService.MANAGE_SCHEDULE);
        requireNotStarted(definition.effectiveFrom(), firstStart, settings.timezone());
        audit(
                access,
                "SHIFT_REVISION_CREATED",
                "Shift",
                shiftId,
                definition.reason(),
                Map.of(
                        "previousRevisionId",
                        old.getId().toString(),
                        "revisionId",
                        next.getId().toString(),
                        "effectiveFrom",
                        definition.effectiveFrom().toString(),
                        "settingsId",
                        settings.settingsId().toString()));
        em.flush();
        return catalog.getShift(shiftId, null, username);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WorkScheduleResponse reviseSchedule(
            Long scheduleId, @NotNull @Valid ScheduleRevisionRequest request, String username) {
        var access = authority(username, ScheduleCatalogService.MANAGE_SCHEDULE);
        finite(request.effectiveFrom());
        WorkSchedule old =
                schedules
                        .findById(scheduleId)
                        .orElseThrow(
                                () ->
                                        new ResourceNotFoundException(
                                                "Không tìm thấy Work Schedule."));
        var family =
                schedules.findAllByOrderByCodeAscRevisionNoAsc().stream()
                        .filter(s -> s.getCode().equals(old.getCode()))
                        .toList();
        scheduleLock.lockAll(family.stream().map(WorkSchedule::getId).toList());
        if (!family.getLast().getId().equals(scheduleId)) throw stale();
        var business = businessTime.lockBusinessDate(clock);
        normalDate(request.effectiveFrom(), business.date());
        if (old.getAvailableFrom() != null
                && !request.effectiveFrom().isAfter(old.getAvailableFrom()))
            throw new BusinessRuleException(
                    "Revision mới phải có ngày hiệu lực sau revision trước.");
        Set<String> keys = new HashSet<>();
        Map<Long, List<ShiftRevision>> configured = new HashMap<>();
        for (var day : request.days()) {
            if (!keys.add(day.weekday() + ":" + day.slot()))
                throw new BusinessRuleException("Trùng weekday/slot.");
            Shift shift = em.find(Shift.class, day.shiftId());
            if (shift == null) throw new ResourceNotFoundException("Không tìm thấy Shift pattern.");
            if (shift.getSlot() != day.slot())
                throw new BusinessRuleException("Slot pattern không khớp Shift.");
            var available =
                    configured.computeIfAbsent(
                            day.shiftId(), revisions::findByShiftIdOrderByRevisionNoAsc);
            if (available.stream()
                    .noneMatch(
                            r ->
                                    !request.effectiveFrom().isBefore(r.getEffectiveFrom())
                                            && (r.getEffectiveTo() == null
                                                    || request.effectiveFrom()
                                                            .isBefore(r.getEffectiveTo()))))
                throw new ConflictException("Shift chưa có revision tại ngày hiệu lực lịch.");
        }
        ScheduleCatalogService.validateWorkHours(
                request.days(), configured, request.effectiveFrom(), old.getCode());
        catalog.validateAmbiguity(request.days(), configured);
        WorkSchedule next = new WorkSchedule();
        next.setCode(old.getCode());
        next.setRevisionNo(old.getRevisionNo() + 1);
        next.setName(TextNormalizer.required(request.name()));
        next.setAvailableFrom(request.effectiveFrom());
        next.setCreatedById(access.accountId());
        schedules.save(next);
        for (var day : request.days()) {
            WorkScheduleDay row = new WorkScheduleDay();
            row.setId(new WorkScheduleDayId(next.getId(), day.weekday(), day.slot()));
            row.setShiftId(day.shiftId());
            em.persist(row);
        }
        recheckBusiness(business, username, ScheduleCatalogService.MANAGE_SCHEDULE);
        audit(
                access,
                "WORK_SCHEDULE_REVISED",
                "WorkSchedule",
                next.getId(),
                request.reason(),
                Map.of(
                        "previousScheduleId",
                        scheduleId.toString(),
                        "availableFrom",
                        request.effectiveFrom().toString(),
                        "revisionNo",
                        next.getRevisionNo().toString()));
        em.flush();
        return catalog.getSchedule(next.getId(), username);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AssignmentResponse changeAssignment(
            Long employee, @NotNull @Valid AssignmentChangeRequest request, String username) {
        var access = authority(username, ScheduleAssignmentService.MANAGE_ASSIGNMENT);
        finite(request.effectiveFrom());
        authorize(
                username,
                employee,
                request.effectiveFrom(),
                request.effectiveFrom().plusDays(1),
                ScheduleAssignmentService.MANAGE_ASSIGNMENT,
                ScheduleAssignmentService.MANAGE_PROTECTED);
        employeeLock.lock(employee);
        lockSourceRows(List.of(employee));
        var timeline = assignments.findByEmployeeIdOrderByEffectiveFromAscIdAsc(employee);
        var old =
                timeline.stream()
                        .filter(a -> a.getId().equals(request.expectedAssignmentId()))
                        .findFirst()
                        .orElseThrow(ScheduleChangeService::stale);
        scheduleLock.lockAll(List.of(old.getScheduleId(), request.scheduleId()));
        em.refresh(old);
        if (!request.effectiveFrom().isAfter(old.getEffectiveFrom())
                || (old.getEffectiveTo() != null
                        && !request.effectiveFrom().isBefore(old.getEffectiveTo()))
                || old.getScheduleId().equals(request.scheduleId())) throw stale();
        LocalDate until = old.getEffectiveTo();
        authorize(
                username,
                employee,
                request.effectiveFrom(),
                until,
                ScheduleAssignmentService.MANAGE_ASSIGNMENT,
                ScheduleAssignmentService.MANAGE_PROTECTED);
        WorkSchedule nextSchedule = em.find(WorkSchedule.class, request.scheduleId());
        em.refresh(nextSchedule);
        if (nextSchedule.getAvailableFrom() != null
                && request.effectiveFrom().isBefore(nextSchedule.getAvailableFrom()))
            throw new BusinessRuleException("Revision lịch chưa có hiệu lực tại ngày đổi.");
        Employee target = em.find(Employee.class, employee);
        em.refresh(target);
        var business = businessTime.lockBusinessDate(clock);
        normalDate(request.effectiveFrom(), business.date());
        if (target.getActualJoinDate() == null
                || target.getActualJoinDate().isAfter(request.effectiveFrom())
                || target.getOnboardingClosedAt() != null)
            throw new ConflictException("Nhân viên chưa có nguồn nhận việc hợp lệ.");
        var lwd = used.approvedLastWorkingDates(employee);
        if (lwd.size() > 1
                || lwd.stream()
                        .anyMatch(
                                s ->
                                        s.getLastWorkingDate() == null
                                                || request.effectiveFrom()
                                                        .isAfter(s.getLastWorkingDate())))
            throw new ConflictException("Ngày đổi lịch ngoài Last Working Date đã duyệt.");
        guardImpacts(
                List.of(
                        new Impact(
                                old.getId(),
                                employee,
                                old.getScheduleId(),
                                request.effectiveFrom(),
                                until)),
                List.of(old.getScheduleId(), request.scheduleId()),
                request.effectiveFrom(),
                username,
                ScheduleAssignmentService.MANAGE_ASSIGNMENT,
                ScheduleAssignmentService.MANAGE_PROTECTED,
                false);
        var settings = businessTime.lockSettingsAt(request.effectiveFrom(), clock);
        // Today requires every possibly affected old/new configured slot still to be unstarted.
        List<LocalTime> affectedStarts = new ArrayList<>();
        for (var day : patterns.findDays(List.of(old.getScheduleId(), request.scheduleId()))) {
            if (day.getId().getWeekday() != request.effectiveFrom().getDayOfWeek().getValue())
                continue;
            var available =
                    revisions.findByShiftIdOrderByRevisionNoAsc(day.getShiftId()).stream()
                            .filter(
                                    r ->
                                            !request.effectiveFrom().isBefore(r.getEffectiveFrom())
                                                    && (r.getEffectiveTo() == null
                                                            || request.effectiveFrom()
                                                                    .isBefore(r.getEffectiveTo())))
                            .toList();
            if (available.size() != 1)
                throw new ConflictException("Ca bị ảnh hưởng thiếu exact revision tại ngày đổi.");
            affectedStarts.add(available.getFirst().getStartTime());
        }
        for (var start : affectedStarts)
            requireNotStarted(request.effectiveFrom(), start, settings.timezone());
        var coverage = used.coverageAt(request.scheduleId(), request.effectiveFrom());
        old.setEffectiveTo(request.effectiveFrom());
        em.flush();
        EmployeeScheduleAssignment next = new EmployeeScheduleAssignment();
        next.setEmployeeId(employee);
        next.setScheduleId(request.scheduleId());
        next.setEffectiveFrom(request.effectiveFrom());
        next.setEffectiveTo(until);
        next.setCreatedById(access.accountId());
        next.setReason(TextNormalizer.required(request.reason()));
        assignments.save(next);
        AttendanceIssue configurationIssue = null;
        if (coverage.isEmpty()) {
            configurationIssue = new AttendanceIssue();
            configurationIssue.setEmployeeId(employee);
            configurationIssue.setScheduleAssignmentId(next.getId());
            configurationIssue.setCode(AttendanceIssue.Code.ATTENDANCE_CYCLE_CONFIGURATION_ISSUE);
            configurationIssue.setBlocking(true);
            configurationIssue.setState(AttendanceIssue.State.OPEN);
            configurationIssue.setDetails(
                    "Thiếu Cycle inclusion cho Schedule "
                            + request.scheduleId()
                            + " tại ngày đổi lịch="
                            + request.effectiveFrom()
                            + ". Thay đổi lịch vẫn có hiệu lực; cần repair cấu hình và kiểm từng"
                            + " work_date trước sinh ca/finalize.");
            configurationIssue.setCreatedById(access.accountId());
            issues.save(configurationIssue);
        }
        recheckBusiness(business, username, ScheduleAssignmentService.MANAGE_ASSIGNMENT);
        for (var start : affectedStarts)
            requireNotStarted(request.effectiveFrom(), start, settings.timezone());
        authorize(
                username,
                employee,
                request.effectiveFrom(),
                until,
                ScheduleAssignmentService.MANAGE_ASSIGNMENT,
                ScheduleAssignmentService.MANAGE_PROTECTED);
        audit(
                access,
                "EMPLOYEE_SCHEDULE_CHANGED",
                "EmployeeScheduleAssignment",
                next.getId(),
                request.reason(),
                Map.of(
                        "previousAssignmentId",
                        old.getId().toString(),
                        "employeeId",
                        employee.toString(),
                        "previousScheduleId",
                        old.getScheduleId().toString(),
                        "scheduleId",
                        request.scheduleId().toString(),
                        "effectiveFrom",
                        request.effectiveFrom().toString(),
                        "effectiveTo",
                        until == null ? "OPEN" : until.toString(),
                        "coverageCheckedOn",
                        request.effectiveFrom().toString(),
                        "cycleId",
                        coverage.map(c -> c.getCycleId().toString()).orElse("NONE"),
                        "inclusionId",
                        coverage.map(c -> c.getInclusionId().toString()).orElse("NONE"),
                        "configurationIssueId",
                        configurationIssue == null
                                ? "NONE"
                                : configurationIssue.getId().toString()));
        em.flush();
        return assignmentReader.list(employee, request.effectiveFrom(), username).getFirst();
    }

    private record Impact(
            Long assignment, Long employee, Long schedule, LocalDate from, LocalDate to) {}

    @SuppressWarnings("unchecked")
    private List<Long> scheduleIds(Long shift) {
        return em.createNativeQuery(
                        "select distinct schedule_id from work_schedule_days where shift_id=:id"
                                + " order by schedule_id",
                        Long.class)
                .setParameter("id", shift)
                .getResultList();
    }

    private List<Impact> impacts(List<Long> ids, LocalDate from) {
        if (ids.isEmpty()) return List.of();
        return em
                .createQuery(
                        "select a from EmployeeScheduleAssignment a where a.scheduleId in :ids and"
                                + " (a.effectiveTo is null or a.effectiveTo>:from) order by a.id",
                        EmployeeScheduleAssignment.class)
                .setParameter("ids", ids)
                .setParameter("from", from)
                .getResultList()
                .stream()
                .map(
                        a ->
                                new Impact(
                                        a.getId(),
                                        a.getEmployeeId(),
                                        a.getScheduleId(),
                                        a.getEffectiveFrom().isAfter(from)
                                                ? a.getEffectiveFrom()
                                                : from,
                                        a.getEffectiveTo()))
                .toList();
    }

    private AuthorizationService.Access authority(String username, String permission) {
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var access = authorization.access(username);
        authorization.requireOrganization(access, permission);
        accounts.lockById(access.accountId()).orElseThrow(AuthorizationService::denied);
        access = authorization.access(username);
        authorization.requireOrganization(access, permission);
        return access;
    }

    private void lockTargets(
            List<Impact> impacts,
            String username,
            String permission,
            String protectedPermission,
            LocalDate from) {
        for (var i : impacts)
            authorize(username, i.employee(), i.from(), i.to(), permission, protectedPermission);
        if (!impacts.isEmpty()) {
            var ids = impacts.stream().map(Impact::employee).distinct().sorted().toList();
            employeeLock.lockAll(ids);
            lockSourceRows(ids);
        }
    }

    private void lockSourceRows(List<Long> ids) {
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
                    .setParameter("ids", ids)
                    .getResultList();
    }

    private void guardImpacts(
            List<Impact> impacts,
            List<Long> schedules,
            LocalDate from,
            String username,
            String permission,
            String protectedPermission,
            boolean sharedChange) {
        LocalDate end =
                impacts.isEmpty()
                        ? LocalDate.of(9999, 12, 31)
                        : impacts.stream()
                                .map(i -> i.to() == null ? LocalDate.of(9999, 12, 31) : i.to())
                                .max(LocalDate::compareTo)
                                .orElseThrow();
        if (repairSources.hasLockedPayroll(from, end)
                || (!schedules.isEmpty()
                        && (sharedChange
                                ? mutationSources.scheduleUsage(schedules, from, end)
                                : mutationSources.sealedScheduleUsage(schedules, from, end))))
            throw new ConflictException("Nguồn hoặc phạm vi Attendance/Payroll đã dùng/khóa.");
        for (var impact : impacts) {
            authorize(
                    username,
                    impact.employee(),
                    impact.from(),
                    impact.to(),
                    permission,
                    protectedPermission);
            LocalDate to = impact.to() == null ? LocalDate.of(9999, 12, 31) : impact.to();
            if (repairSources.hasUnpublishedPlan(impact.employee(), impact.from(), to))
                throw new ConflictException("Nguồn Lifecycle chưa được publish đầy đủ.");
            var settingsAtFrom = businessTime.lockSettingsAt(impact.from(), clock);
            Instant evidence =
                    impact.from().atStartOfDay(ZoneId.of(settingsAtFrom.timezone())).toInstant();
            Instant evidenceTo = to.atStartOfDay(ZoneId.of(settingsAtFrom.timezone())).toInstant();
            for (var settings : sources.settings(impact.from(), to)) {
                Instant candidate =
                        impact.from()
                                .atStartOfDay(ZoneId.of(settings.getBusinessTimezone()))
                                .toInstant();
                if (candidate.isBefore(evidence)) evidence = candidate;
                Instant last =
                        to.atStartOfDay(ZoneId.of(settings.getBusinessTimezone())).toInstant();
                if (last.isAfter(evidenceTo)) evidenceTo = last;
            }
            if (mutationSources.employeeUsage(
                    impact.employee(), impact.from(), to, evidence, evidenceTo))
                throw new ConflictException("Nguồn đã được sử dụng hoặc đã khóa; cần correction.");
        }
    }

    private void authorize(
            String username,
            Long employee,
            LocalDate from,
            LocalDate to,
            String permission,
            String protectedPermission) {
        var access = authorization.access(username);
        authorization.requireOrganization(access, permission);
        LocalDate end = to == null ? LocalDate.of(9999, 12, 31) : to;
        SortedSet<LocalDate> dates = new TreeSet<>(sources.authorityDates(employee, from, end));
        dates.add(from);
        dates.add(end.minusDays(1));
        for (LocalDate date : dates)
            if (!authorization.canEmployee(access, permission, protectedPermission, employee, date))
                throw AuthorizationService.denied();
    }

    private void audit(
            AuthorizationService.Access access,
            String action,
            String type,
            Long id,
            String reason,
            Map<String, String> facts) {
        AuditLog entry = new AuditLog();
        UserAccount actor = em.getReference(UserAccount.class, access.accountId());
        entry.setActor(actor);
        entry.setActorUsername(actor.getUsername());
        entry.setAction(action);
        entry.setEntityType(type);
        entry.setEntityId(id);
        entry.setReason(TextNormalizer.required(reason));
        entry.setAfterData(new AuditData(1, facts));
        entry.setOccurredAt(LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        em.persist(entry);
    }

    private void recheckBusiness(
            EmployeeIdentityService.BusinessDateContext before,
            String username,
            String permission) {
        var after = businessTime.lockBusinessDate(clock);
        authorization.requireOrganization(authorization.access(username), permission);
        if (!before.settingsId().equals(after.settingsId()) || !before.date().equals(after.date()))
            throw stale();
    }

    private void normalDate(LocalDate from, LocalDate today) {
        if (from.isBefore(today))
            throw new BusinessRuleException(
                    "Không backdate thay đổi lịch thông thường; cần correction.");
    }

    private void requireNotStarted(LocalDate day, LocalTime time, String zone) {
        if (!clock.instant().isBefore(day.atTime(time).atZone(ZoneId.of(zone)).toInstant()))
            throw new ConflictException("Ca bị ảnh hưởng đã bắt đầu; cần correction.");
    }

    private void finite(LocalDate date) {
        if (date.getYear() < 1 || date.getYear() > 9999)
            throw new BusinessRuleException("Ngày phải hữu hạn, định dạng YYYY-MM-DD.");
    }

    private static ConflictException stale() {
        return new ConflictException(
                "Nguồn hoặc timeline đã thay đổi. Vui lòng tải lại và thực hiện lại.");
    }
}
