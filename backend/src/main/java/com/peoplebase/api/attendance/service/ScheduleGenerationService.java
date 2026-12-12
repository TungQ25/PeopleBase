package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.ScheduleGenerationDtos.*;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.*;
import com.peoplebase.api.attendance.entity.ScheduledShift;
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
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
public class ScheduleGenerationService {
    public static final String GENERATE = "attendance.generate_schedule";
    public static final String GENERATE_PROTECTED = "attendance.generate_schedule_protected";
    private final ScheduledShiftPreviewService projection;
    private final SchedulePreviewSourceRepository sources;
    private final ScheduledShiftRepository shifts;
    private final ScheduleAssignmentEmployeeLock employeeLock;
    private final AttendanceCycleScheduleLock scheduleLock;
    private final WorkCalendarDateLock dateLock;
    private final UserAccountRepository accounts;
    private final AuthorizationService authorization;
    private final EmployeeIdentityService businessTime;
    private final Clock clock;
    private final EntityManager em;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public GenerationResponse generate(
            Long employeeId, @NotNull @Valid GenerateRequest request, String username) {
        validateRange(request.from(), request.to());
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var access = authorization.access(username);
        authorization.requireOrganization(access, GENERATE);
        accounts.lockById(access.accountId()).orElseThrow(AuthorizationService::denied);
        requireTarget(username, employeeId, request.from(), request.to());
        employeeLock.lock(employeeId);
        lockEmployeeSources(employeeId);
        var before = sources.assignments(employeeId, request.from(), request.to());
        var assignmentIds = before.stream().map(a -> a.getId()).toList();
        scheduleLock.lockAll(before.stream().map(a -> a.getScheduleId()).distinct().toList());
        for (var a : before)
            em.createNativeQuery(
                            "select id from employee_schedule_assignments where id=:id for share",
                            Long.class)
                    .setParameter("id", a.getId())
                    .getResultList();
        for (LocalDate d = request.from(); d.isBefore(request.to()); d = d.plusDays(1))
            dateLock.lock(d);
        em.clear(); // Reread managed facts as well as SQL facts after all waits.
        if (!assignmentIds.equals(
                sources.assignments(employeeId, request.from(), request.to()).stream()
                        .map(a -> a.getId())
                        .toList()))
            throw new ConflictException(
                    "Timeline lịch đã thay đổi trong lúc chờ khóa. Vui lòng thực hiện lại.");
        var business = businessTime.lockBusinessDate(clock);
        if (request.from().isBefore(business.date()))
            throw new BusinessRuleException(
                    "Không sinh ca thông thường cho ngày quá khứ; cần correction.");
        for (LocalDate d = request.from(); d.isBefore(request.to()); d = d.plusDays(1))
            businessTime.lockSettingsAt(d, clock);
        var plan =
                projection.project(
                        employeeId,
                        new PreviewRequest(request.from(), request.to()),
                        username,
                        GENERATE,
                        GENERATE_PROTECTED,
                        false);
        List<GeneratedShift> output = new ArrayList<>();
        List<Long> created = new ArrayList<>();
        for (var day : plan.days()) {
            if (day.sourceCorrectionId() != null)
                throw new ConflictException(
                        "Ngày đã có source correction; đọc phiên bản hiệu lực, không sinh lại ca"
                            + " gốc.");
            if (!day.diagnostics().isEmpty())
                throw new ConflictException(
                        "Nguồn lịch chưa đủ tại "
                                + day.workDate()
                                + ": "
                                + day.diagnostics().getFirst().code());
            if (day.contexts().stream()
                    .anyMatch(
                            c ->
                                    Set.of(
                                                    "ACTUAL_JOIN_UNCONFIRMED",
                                                    "BEFORE_ACTUAL_JOIN",
                                                    "AFTER_APPROVED_LWD",
                                                    "RESIGNED",
                                                    "ONBOARDING_CLOSED")
                                            .contains(c)))
                throw new ConflictException(
                        "Ngày sinh ca nằm ngoài khoảng nhận việc/Last Working Date đã xác nhận: "
                                + day.workDate());
            for (var candidate : day.candidates()) {
                var existing =
                        day.storedShifts().stream()
                                .filter(s -> s.slot() == candidate.slot())
                                .toList();
                if (!existing.isEmpty()) {
                    if (existing.stream()
                            .anyMatch(s -> !Boolean.TRUE.equals(s.matchesPreviewSources())))
                        throw new ConflictException("Ca đã lưu khác nguồn; cần correction.");
                    var latest = existing.getLast();
                    output.add(result(latest.id(), day, candidate, false));
                    continue;
                }
                Instant start =
                        day.workDate()
                                .atTime(candidate.revision().startTime())
                                .atZone(ZoneId.of(day.settings().timezone()))
                                .toInstant();
                if (!clock.instant().isBefore(start))
                    throw new ConflictException("Ca đã bắt đầu; cần correction.");
                if (hasConsumers(employeeId, day))
                    throw new ConflictException(
                            "Ngày đã có nguồn sử dụng hoặc nằm trong phạm vi đã khóa; cần"
                                + " correction.");
                ScheduledShift row = new ScheduledShift();
                row.setEmployeeId(employeeId);
                row.setWorkDate(day.workDate());
                row.setSlot(candidate.slot());
                row.setRevisionNo(1);
                row.setScheduleAssignmentId(day.assignmentId());
                row.setScheduleId(day.scheduleId());
                row.setShiftId(candidate.shiftId());
                row.setShiftRevisionId(candidate.revision().id());
                row.setOrganizationSettingsId(day.settings().id());
                row.setBusinessTimezone(day.settings().timezone());
                row.setCalendarDayId(day.calendar() == null ? null : day.calendar().id());
                row.setCreatedById(access.accountId());
                shifts.save(row);
                created.add(row.getId());
                output.add(result(row.getId(), day, candidate, true));
            }
        }
        // A clock cutover during a batch must roll back every row, not just the last slot.
        var checked = businessTime.lockBusinessDate(clock);
        if (!business.settingsId().equals(checked.settingsId())
                || !business.date().equals(checked.date()))
            throw new ConflictException(
                    "Settings hoặc ngày nghiệp vụ đã thay đổi. Vui lòng thực hiện lại.");
        for (var day : plan.days()) {
            var settings = businessTime.lockSettingsAt(day.workDate(), clock);
            if (!settings.settingsId().equals(day.settings().id())
                    || !settings.timezone().equals(day.settings().timezone()))
                throw new ConflictException("Settings nguồn đã thay đổi.");
            for (var candidate : day.candidates())
                if (output.stream()
                                .anyMatch(
                                        s ->
                                                s.created()
                                                        && s.workDate().equals(day.workDate())
                                                        && s.slot() == candidate.slot())
                        && !clock.instant()
                                .isBefore(
                                        day.workDate()
                                                .atTime(candidate.revision().startTime())
                                                .atZone(ZoneId.of(settings.timezone()))
                                                .toInstant()))
                    throw new ConflictException(
                            "Ca đã bắt đầu trong lúc xử lý. Vui lòng dùng correction.");
        }
        requireTarget(username, employeeId, request.from(), request.to());
        if (!created.isEmpty()) {
            AuditLog audit = new AuditLog();
            UserAccount actor = em.getReference(UserAccount.class, access.accountId());
            audit.setActor(actor);
            audit.setActorUsername(actor.getUsername());
            audit.setAction("SCHEDULED_SHIFTS_GENERATED");
            audit.setEntityType("Employee");
            audit.setEntityId(employeeId);
            audit.setReason(TextNormalizer.required(request.reason()));
            audit.setAfterData(
                    new AuditData(
                            1,
                            Map.of(
                                    "from",
                                    request.from().toString(),
                                    "to",
                                    request.to().toString(),
                                    "shiftIds",
                                    created.toString(),
                                    "sources",
                                    output.toString(),
                                    "clockSettingsId",
                                    checked.settingsId().toString(),
                                    "businessDate",
                                    checked.date().toString(),
                                    "checkedAt",
                                    checked.checkedAt().toString())));
            audit.setOccurredAt(LocalDateTime.ofInstant(checked.checkedAt(), ZoneOffset.UTC));
            em.persist(audit);
        }
        em.flush();
        return new GenerationResponse(
                employeeId, request.from(), request.to(), List.copyOf(output));
    }

    private GeneratedShift result(Long id, DayPreview day, Candidate candidate, boolean created) {
        return new GeneratedShift(
                id,
                day.workDate(),
                candidate.slot(),
                day.assignmentId(),
                candidate.revision().id(),
                day.settings().id(),
                day.calendar() == null ? null : day.calendar().id(),
                day.cycle().inclusionId(),
                created);
    }

    private void requireTarget(String username, Long employee, LocalDate from, LocalDate to) {
        var access = authorization.access(username);
        authorization.requireOrganization(access, GENERATE);
        SortedSet<LocalDate> dates = new TreeSet<>(sources.authorityDates(employee, from, to));
        dates.add(from);
        dates.add(to.minusDays(1));
        for (var date : dates)
            if (!authorization.canEmployee(access, GENERATE, GENERATE_PROTECTED, employee, date))
                throw AuthorizationService.denied();
    }

    private void lockEmployeeSources(Long employee) {
        for (String table :
                List.of("employee_assignments", "manager_assignments", "employee_status_periods"))
            em.createNativeQuery(
                            "select id from "
                                    + table
                                    + " where "
                                    + (table.equals("manager_assignments")
                                            ? "manager_id"
                                            : "employee_id")
                                    + "=:id order by id for share",
                            Long.class)
                    .setParameter("id", employee)
                    .getResultList();
    }

    private boolean hasConsumers(Long employee, DayPreview day) {
        LocalDate date = day.workDate();
        ZoneId zone = ZoneId.of(day.settings().timezone());
        return (Boolean)
                em.createNativeQuery(
                                """
select exists(select 1 from attendance_results where employee_id=:employee and work_date=:date)
    or exists(select 1 from leave_schedule_dependencies where employee_id=:employee and work_date=:date)
    or exists(select 1 from overtime_request_details where employee_id=:employee and work_date=:date)
    or exists(select 1 from payroll_work_credit_results where employee_id=:employee and work_date=:date)
    or exists(select 1 from attendance_logs where employee_id=:employee and event_at>=:start and event_at<:end)
    or exists(select 1 from attendance_log_revisions r join attendance_logs l on l.id=r.log_id
        where l.employee_id=:employee and r.event_at>=:start and r.event_at<:end)
    or exists(select 1 from attendance_periods p join attendance_period_versions v on v.period_id=p.id
        join attendance_cycle_schedules s on s.cycle_id=p.cycle_id
        where v.sealed and s.schedule_id=:schedule and s.effective_period @> cast(:date as date) and p.period_span @> cast(:date as date))
    or exists(select 1 from payroll_periods p where p.period_span @> cast(:date as date)
        and (p.status<>'OPEN' or exists(select 1 from payroll_source_snapshots s where s.period_id=p.id and s.sealed)))
""",
                                Boolean.class)
                        .setParameter("employee", employee)
                        .setParameter("date", date)
                        .setParameter("schedule", day.scheduleId())
                        .setParameter("start", date.atStartOfDay(zone).toInstant())
                        .setParameter("end", date.plusDays(1).atStartOfDay(zone).toInstant())
                        .getSingleResult();
    }

    static void validateRange(LocalDate from, LocalDate to) {
        if (from.getYear() < 1
                || from.getYear() > 9999
                || to.getYear() < 1
                || to.getYear() > 9999
                || ChronoUnit.DAYS.between(from, to) < 1
                || ChronoUnit.DAYS.between(from, to) > 366)
            throw new BusinessRuleException(
                    "Khoảng ngày phải hữu hạn, từ 1 đến 366 ngày, to không bao gồm.");
    }
}
