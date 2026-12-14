package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.ScheduleCorrectionDtos.*;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.*;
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
public class ScheduleSourceCorrectionService {
    public static final String CORRECT = "attendance.correct_schedule_source";
    public static final String PROTECTED = "attendance.correct_schedule_source_protected";
    private final ScheduledShiftPreviewService projection;
    private final SchedulePreviewSourceRepository sources;
    private final ScheduleCorrectionRepository corrections;
    private final ScheduleSourceInvalidationService invalidations;
    private final ScheduleConsumerReconciliationService consumerReviews;
    private final WorkCalendarRepository calendar;
    private final WorkScheduleDayRepository patterns;
    private final ShiftRevisionRepository revisions;
    private final AssignmentSourceRepository assignmentSources;
    private final AttendancePeriodCoverageRepository periods;
    private final ScheduleAssignmentEmployeeLock employeeLock;
    private final AttendanceCycleScheduleLock scheduleLock;
    private final WorkCalendarDateLock dateLock;
    private final UserAccountRepository accounts;
    private final AuthorizationService authorization;
    private final EmployeeIdentityService businessTime;
    private final Clock clock;
    private final EntityManager em;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SourceCorrectionResponse correct(
            Long employee, @NotNull @Valid CorrectSourceRequest request, String username) {
        finite(request.workDate());
        var access = authority(username);
        authorize(username, employee, request.workDate());
        employeeLock.lock(employee);
        lockEmployeeSources(List.of(employee));
        var base = sources.stored(employee, request.workDate(), request.workDate().plusDays(1));
        List<Long> schedules =
                new ArrayList<>(base.stream().map(ScheduledShift::getScheduleId).toList());
        schedules.add(request.replacementScheduleId());
        corrections
                .current(employee, request.workDate(), request.workDate().plusDays(1))
                .forEach(c -> schedules.add(c.getScheduleId()));
        scheduleLock.lockAll(schedules);
        dateLock.lock(request.workDate());
        em.clear();
        base = sources.stored(employee, request.workDate(), request.workDate().plusDays(1));
        if (!base.stream()
                .map(ScheduledShift::getId)
                .sorted()
                .toList()
                .equals(request.expectedStoredShiftIds().stream().distinct().sorted().toList()))
            throw stale();
        var current =
                corrections.current(employee, request.workDate(), request.workDate().plusDays(1));
        int revision = current.isEmpty() ? 0 : current.getFirst().getRevisionNo();
        if (revision != request.expectedRevisionNo()) throw stale();
        var business = businessTime.lockBusinessDate(clock);
        var day = checkedDay(employee, request.workDate(), username);
        var slots = replacement(request.replacementScheduleId(), request.workDate());
        var inclusion =
                assignmentSources
                        .coverageAt(request.replacementScheduleId(), request.workDate())
                        .orElseThrow(
                                () ->
                                        new ConflictException(
                                                "Schedule thay thế thiếu Cycle inclusion cho ngày"
                                                        + " correction."));
        var reopened = reopenedDay(employee, request.workDate());
        if (reopened == null || reopened.cycleId() != inclusion.getCycleId())
            guardGlobalConsumers(request.workDate());
        var impact = guardConsumers(employee, request.workDate(), day.settings().timezone(), SourceUse.CREATE_CORRECTION, reopened);
        var holiday = calendar.states(request.workDate(), request.workDate().plusDays(1));
        var active =
                holiday.stream()
                        .filter(WorkCalendarRepository.CalendarState::getActive)
                        .findFirst()
                        .orElse(null);
        if ((day.sourceCorrectionId() != null
                        || day.storedShifts().stream()
                                .allMatch(s -> Boolean.TRUE.equals(s.matchesPreviewSources())))
                && day.scheduleId().equals(request.replacementScheduleId())
                && day.candidates().equals(slots)
                && Objects.equals(
                        day.calendar() == null ? null : day.calendar().id(),
                        active == null ? null : active.getId())
                && Objects.equals(
                        day.calendar() == null ? null : day.calendar().type(),
                        active == null ? null : active.getDayType()))
            throw new ConflictException("Không có thay đổi nguồn lịch.");
        var result =
                append(
                        employee,
                        request.workDate(),
                        base.getFirst().getId(),
                        request.replacementScheduleId(),
                        day.settings(),
                        inclusion.getInclusionId(),
                        active == null ? null : active.getId(),
                        active == null ? null : active.getDayType(),
                        holiday.isEmpty() ? 0 : holiday.getFirst().getRevisionNo(),
                        revision + 1,
                        slots,
                        request.reason(),
                        access.accountId(),
                        impact);
        revalidate(username, employee, request.workDate(), business);
        audit(
                access,
                "SCHEDULE_SOURCE_CORRECTED",
                "ScheduleSourceCorrection",
                result.id(),
                request.reason(),
                Map.of(
                        "employeeId",
                        employee.toString(),
                        "workDate",
                        request.workDate().toString(),
                        "previousRevisionNo",
                        Integer.toString(revision),
                        "source",
                        result.toString(),
                        "checkedAt",
                        clock.instant().toString()));
        em.flush();
        return result;
    }

    private enum SourceUse { SCHEDULE, CREATE_CORRECTION, BASE_EVIDENCE, REVISION, MISSING_APPLICATION }

    void guardExceptionCorrection(Long employee, LocalDate date, String timezone, long period) {
        if (hasConsumers(employee, date, SourceUse.REVISION) || locked(date, period, employee))
            throw new ConflictException("Cần đối soát nguồn phụ thuộc trước khi điều chỉnh chấm công.");
        invalidations.capture(employee, date, timezone);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CalendarCorrectionResponse correctCalendar(
            @NotNull @Valid CorrectCalendarRequest request, String username) {
        finite(request.workDate());
        var access = authority(username);
        authorization.requireOrganization(
                authorization.access(username), WorkCalendarService.MANAGE_CALENDAR);
        LocalDate date = request.workDate();
        var targets = calendarTargets(date);
        for (Long target : targets) authorize(username, target, date);
        if (!targets.isEmpty()) {
            employeeLock.lockAll(targets);
            lockEmployeeSources(targets);
        }
        var schedules = calendarSchedules(date);
        scheduleLock.lockAll(schedules);
        dateLock.lock(date);
        em.clear();
        if (!targets.equals(calendarTargets(date)) || !schedules.equals(calendarSchedules(date)))
            throw stale();
        var business = businessTime.lockBusinessDate(clock);
        var settings = businessTime.lockSettingsAt(date, clock);
        // This guard includes theoretical locked scopes even when no Employee or shift row exists.
        guardGlobalConsumers(date);
        Map<Long, ScheduleSourceInvalidationService.Impact> impacts = new LinkedHashMap<>();
        for (Long target : targets)
            impacts.put(target, guardConsumers(target, date, settings.timezone(),SourceUse.CREATE_CORRECTION));
        var states = calendar.states(date, date.plusDays(1));
        var old = states.isEmpty() ? null : states.getFirst();
        if ((old == null ? -1 : old.getRevisionNo()) != request.expectedRevisionNo()) throw stale();
        if (old == null && !request.active())
            throw new ConflictException("Ngày chưa có holiday để hủy.");
        if (old != null
                && old.getActive() == request.active()
                && old.getDayType().equals(request.dayType().name())
                && old.getName().equals(TextNormalizer.required(request.name())))
            throw new ConflictException("Không có thay đổi Calendar.");
        List<DayPreview> days = new ArrayList<>();
        List<Long> materialized = new ArrayList<>();
        for (Long target : targets)
            if (!sources.stored(target, date, date.plusDays(1)).isEmpty()) {
                days.add(checkedDay(target, date, username, true));
                materialized.add(target);
            }
        Long calendarId;
        int calendarRevision;
        if (old == null) {
            WorkCalendarDay day = new WorkCalendarDay();
            day.setCalendarDate(date);
            day.setDayType(request.dayType());
            day.setName(TextNormalizer.required(request.name()));
            day.setCreatedById(access.accountId());
            calendar.save(day);
            calendarId = day.getId();
            calendarRevision = 0;
        } else {
            calendarId = old.getId();
            calendarRevision = old.getRevisionNo() + 1;
            em.createNativeQuery(
                            """
insert into work_calendar_adjustments(calendar_day_id,revision_no,active,day_type,name,reason,created_by_id)
values (:id,:revision,:active,:type,:name,:reason,:actor)
""")
                    .setParameter("id", calendarId)
                    .setParameter("revision", calendarRevision)
                    .setParameter("active", request.active())
                    .setParameter("type", request.dayType().name())
                    .setParameter("name", TextNormalizer.required(request.name()))
                    .setParameter("reason", TextNormalizer.required(request.reason()))
                    .setParameter("actor", access.accountId())
                    .executeUpdate();
        }
        List<SourceCorrectionResponse> output = new ArrayList<>();
        for (int i = 0; i < materialized.size(); i++) {
            Long employee = materialized.get(i);
            var day = days.get(i);
            var stored = sources.stored(employee, date, date.plusDays(1));
            output.add(
                    append(
                            employee,
                            date,
                            stored.getFirst().getId(),
                            day.scheduleId(),
                            day.settings(),
                            day.cycle().inclusionId(),
                            request.active() ? calendarId : null,
                            request.active() ? request.dayType().name() : null,
                            calendarRevision,
                            day.sourceRevisionNo() + 1,
                            day.candidates(),
                            request.reason(),
                            access.accountId(),
                            impacts.get(employee)));
        }
        for (Long target : targets) revalidate(username, target, date, business);
        if (targets.isEmpty()) checkBusiness(business);
        authorization.requireOrganization(
                authorization.access(username), WorkCalendarService.MANAGE_CALENDAR);
        audit(
                access,
                "WORK_CALENDAR_SOURCE_CORRECTED",
                "WorkCalendarDay",
                calendarId,
                request.reason(),
                Map.of(
                        "workDate",
                        date.toString(),
                        "previousRevisionNo",
                        old == null ? "ABSENT" : Integer.toString(old.getRevisionNo()),
                        "revisionNo",
                        Integer.toString(calendarRevision),
                        "active",
                        request.active().toString(),
                        "dayType",
                        request.dayType().name(),
                        "corrections",
                        output.toString(),
                        "checkedAt",
                        clock.instant().toString()));
        em.flush();
        return new CalendarCorrectionResponse(calendarId, calendarRevision, List.copyOf(output));
    }

    private DayPreview checkedDay(Long employee, LocalDate date, String username) {
        return checkedDay(employee, date, username, false);
    }

    private DayPreview checkedDay(
            Long employee, LocalDate date, String username, boolean calendarOnly) {
        var day =
                projection
                        .project(
                                employee,
                                new PreviewRequest(date, date.plusDays(1)),
                                username,
                                CORRECT,
                                PROTECTED,
                                false)
                        .days()
                        .getFirst();
        // A company-wide Calendar change only classifies an already stored trace.
        // A known approved LWD does not turn that trace into normal scheduled work.
        boolean retainedAfterLwd =
                calendarOnly
                        && day.employment().resignationRequestId() != null
                        && day.employment().approvedLastWorkingDate() != null
                        && date.isAfter(day.employment().approvedLastWorkingDate());
        if (day.diagnostics().stream()
                .anyMatch(
                        d ->
                                !Set.of("STORED_SOURCE_DIFFERS", "PENDING_SOURCE_RECONCILIATION", "STALE_SOURCE_RECONCILIATION")
                                                .contains(d.code())
                                        && !(retainedAfterLwd
                                                && "RESIGNATION_NOT_APPLIED".equals(d.code()))))
            throw new ConflictException("Nguồn Employee/lịch chưa đủ để correction.");
        if (day.contexts().stream()
                .anyMatch(
                        c ->
                                Set.of(
                                                        "ACTUAL_JOIN_UNCONFIRMED",
                                                        "BEFORE_ACTUAL_JOIN",
                                                        "ONBOARDING_CLOSED")
                                                .contains(c)
                                        || (!retainedAfterLwd
                                                && Set.of("AFTER_APPROVED_LWD", "RESIGNED")
                                                        .contains(c))))
            throw new ConflictException(
                    "Correction nằm ngoài nguồn nhận việc/Last Working Date hợp lệ.");
        if (day.storedShifts().isEmpty())
            throw new ConflictException(
                    "Chỉ correction nguồn đã có ca lưu; dùng sinh ca cho lịch chưa sử dụng.");
        businessTime.lockSettingsAt(date, clock);
        return day;
    }

    private List<Candidate> replacement(Long schedule, LocalDate date) {
        WorkSchedule source = em.find(WorkSchedule.class, schedule);
        if (source == null) throw new ResourceNotFoundException("Không tìm thấy Work Schedule thay thế.");
        em.refresh(source);
        if (source.getAvailableFrom() != null && date.isBefore(source.getAvailableFrom()))
            throw new ConflictException(
                    "Revision lịch thay thế chưa có hiệu lực tại ngày correction.");
        List<Candidate> output = new ArrayList<>();
        for (var p : patterns.findDays(List.of(schedule)))
            if (p.getId().getWeekday() == date.getDayOfWeek().getValue()) {
                var available =
                        revisions.findByShiftIdOrderByRevisionNoAsc(p.getShiftId()).stream()
                                .filter(
                                        r ->
                                                !date.isBefore(r.getEffectiveFrom())
                                                        && (r.getEffectiveTo() == null
                                                                || date.isBefore(
                                                                        r.getEffectiveTo())))
                                .toList();
                if (available.size() != 1)
                    throw new ConflictException(
                            "Shift thay thế thiếu exact revision cho ngày correction.");
                var r = available.getFirst();
                output.add(
                        new Candidate(
                                p.getId().getSlot(),
                                p.getShiftId(),
                                new RevisionSource(
                                        r.getId(),
                                        r.getRevisionNo(),
                                        r.getEffectiveFrom(),
                                        r.getEffectiveTo(),
                                        r.getStartTime(),
                                        r.getEndTime(),
                                        r.getCheckinFrom(),
                                        r.getCheckinTo(),
                                        r.getCheckoutFrom(),
                                        r.getCheckoutTo(),
                                        r.getLateGraceMinutes(),
                                        r.getEarlyGraceMinutes())));
            }
        return List.copyOf(output);
    }

    private SourceCorrectionResponse append(
            Long employee,
            LocalDate date,
            Long anchor,
            Long schedule,
            SettingsSource settings,
            Long inclusion,
            Long calendarId,
            String calendarType,
            int calendarRevision,
            int revision,
            List<Candidate> slots,
            String reason,
            Long actor,
            ScheduleSourceInvalidationService.Impact impact) {
        Long id =
                (Long)
                        em.createNativeQuery(
                                        """
insert into schedule_source_corrections(employee_id,work_date,revision_no,anchor_shift_id,schedule_id,cycle_inclusion_id,
    organization_settings_id,business_timezone,calendar_day_id,calendar_type,calendar_revision_no,slot_count,reason,created_by_id)
values (:employee,:date,:revision,:anchor,:schedule,:inclusion,:settings,:zone,:calendar,:type,:calendarRevision,:slots,:reason,:actor) returning id
""",
                                        Long.class)
                                .setParameter("employee", employee)
                                .setParameter("date", date)
                                .setParameter("revision", revision)
                                .setParameter("anchor", anchor)
                                .setParameter("schedule", schedule)
                                .setParameter("inclusion", inclusion)
                                .setParameter("settings", settings.id())
                                .setParameter("zone", settings.timezone())
                                .setParameter("calendar", calendarId)
                                .setParameter("type", calendarType)
                                .setParameter("calendarRevision", calendarRevision)
                                .setParameter("slots", slots.size())
                                .setParameter("reason", TextNormalizer.required(reason))
                                .setParameter("actor", actor)
                                .getSingleResult();
        for (var slot : slots)
            em.createNativeQuery(
                            """
insert into schedule_source_correction_slots(correction_id,schedule_id,work_date,slot,shift_id,shift_revision_id)
values (:id,:schedule,:date,:slot,:shift,:revision)
""")
                    .setParameter("id", id)
                    .setParameter("schedule", schedule)
                    .setParameter("date", date)
                    .setParameter("slot", slot.slot().name())
                    .setParameter("shift", slot.shiftId())
                    .setParameter("revision", slot.revision().id())
                    .executeUpdate();
        consumerReviews.record(id,employee,date,actor);
        return new SourceCorrectionResponse(
                id,
                employee,
                date,
                revision,
                anchor,
                schedule,
                settings.id(),
                calendarId,
                inclusion,
                slots,
                invalidations.record(id, employee, date, anchor, actor, impact));
    }

    private AuthorizationService.Access authority(String username) {
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var access = authorization.access(username);
        authorization.requireOrganization(access, CORRECT);
        accounts.lockById(access.accountId()).orElseThrow(AuthorizationService::denied);
        authorization.requireOrganization(authorization.access(username), CORRECT);
        return access;
    }

    private void authorize(String username, Long employee, LocalDate date) {
        var access = authorization.access(username);
        authorization.requireOrganization(access, CORRECT);
        if (!authorization.canEmployee(access, CORRECT, PROTECTED, employee, date))
            throw AuthorizationService.denied();
    }

    void lockEmployeeSources(List<Long> employees) {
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
    }

    @SuppressWarnings("unchecked")
    private List<Long> calendarTargets(LocalDate date) {
        return em.createNativeQuery(
                        """
select employee_id from employee_schedule_assignments where effective_period @> cast(:date as date)
union select employee_id from scheduled_shifts where work_date=:date order by employee_id
""",
                        Long.class)
                .setParameter("date", date)
                .getResultList();
    }

    @SuppressWarnings("unchecked")
    private List<Long> calendarSchedules(LocalDate date) {
        return em.createNativeQuery(
                        """
select schedule_id from employee_schedule_assignments where effective_period @> cast(:date as date)
union select schedule_id from scheduled_shifts where work_date=:date
union select schedule_id from current_schedule_source_corrections where work_date=:date order by schedule_id
""",
                        Long.class)
                .setParameter("date", date)
                .getResultList();
    }

    ScheduleSourceInvalidationService.Impact guardConsumers(
            Long employee, LocalDate date, String timezone) {
        return guardConsumers(employee, date, timezone, SourceUse.SCHEDULE);
    }

    // A BASE punch is input to an approved OT detail. Revisions and schedule
    // corrections still use the strict guard, as do days with any confirmed history.
    void guardBaseEvidence(Long employee, LocalDate date, String timezone) {
        guardConsumers(employee, date, timezone, SourceUse.BASE_EVIDENCE);
    }

    void guardManualRevision(Long employee, LocalDate date, String timezone, boolean base) {
        guardConsumers(employee, date, timezone, base ? SourceUse.REVISION : SourceUse.SCHEDULE);
    }

    private ScheduleSourceInvalidationService.Impact guardConsumers(
            Long employee, LocalDate date, String timezone, SourceUse use) {
        return guardConsumers(employee, date, timezone, use, reopenedDay(employee, date));
    }

    private AttendancePeriodCoverageRepository.ReopenedDay reopenedDay(Long employee, LocalDate date) {
        var rows = periods.lockReopenedDay(employee, date);
        if (rows.isEmpty()) return null;
        if (rows.size() != 1) throw lockedSource();
        var day = rows.getFirst();
        if (periods.reopenBlocked(day.periodId(), day.versionId())) throw lockedSource();
        return day;
    }

    private ScheduleSourceInvalidationService.Impact guardConsumers(
            Long employee, LocalDate date, String timezone, SourceUse use,
            AttendancePeriodCoverageRepository.ReopenedDay reopened) {
        if (hasConsumers(employee, date, use))
            throw new ConflictException(
                    "Nguồn đã có Missing Attendance/Leave/OT/Payroll consumer; cần luồng"
                        + " approval/đối soát tương ứng trước correction.");
        if (locked(date, reopened == null ? null : reopened.periodId(), employee)) throw lockedSource();
        return invalidations.capture(employee, date, timezone);
    }

    // Only the missing-request writer may process separate events on the same day.
    boolean canApplyMissing(Long employee, LocalDate date, long period) {
        return !hasConsumers(employee, date, SourceUse.MISSING_APPLICATION) && !locked(date, period, employee);
    }

    private boolean hasConsumers(Long employee, LocalDate date, SourceUse use) {
        return (Boolean)
                        em.createNativeQuery(
                                        """
select (not :proposal and exists(select 1 from leave_current_days l join workflow_requests w on w.id=l.request_id
        where l.employee_id=:employee and l.work_date=:date and w.status in ('DRAFT','PENDING','APPROVED'))
        and (not :allowLeave or exists(select from current_schedule_source_corrections
            where employee_id=:employee and work_date=:date)))
    or exists(select 1 from overtime_request_details d join workflow_requests w on w.id=d.request_id
        where d.employee_id=:employee and d.work_date=:date
          and ((not :proposal and w.status not in ('REJECTED','CANCELLED')
                and (not :baseEvidence or w.status<>'APPROVED' or d.approved_span is null))
               or d.last_confirmation_no<>0 or exists(select from overtime_postings p where p.detail_id=d.id)))
    or exists(select 1 from payroll_work_credit_results where employee_id=:employee and work_date=:date)
    or exists(select 1 from missing_attendance_requests m join workflow_requests w on w.id=m.request_id
        join scheduled_shifts s on s.id=m.scheduled_shift_id
        where not :proposal and w.target_employee_id=:employee and s.work_date=:date and w.status not in ('REJECTED','CANCELLED')
            and not (w.status='COMPLETED' and exists(select from attendance_logs l where l.missing_request_id=w.id and l.source='MANUAL'))
            and not (:missing and w.status in ('PENDING','APPROVED','COMPLETED')))
""",
                                        Boolean.class)
                                .setParameter("employee", employee)
                                .setParameter("date", date)
                                .setParameter("baseEvidence", use == SourceUse.BASE_EVIDENCE || use == SourceUse.MISSING_APPLICATION)
                                .setParameter("proposal",use==SourceUse.CREATE_CORRECTION)
                                .setParameter("missing", use == SourceUse.MISSING_APPLICATION)
                                .setParameter("allowLeave", use != SourceUse.SCHEDULE)
                                .getSingleResult();
    }

    private void guardGlobalConsumers(LocalDate date) {
        if (locked(date, null, null)) throw lockedSource();
    }

    private ConflictException lockedSource() {
        return new ConflictException(
                    "Ngày nằm trong Attendance/Payroll đã khóa; cần reopen/đối soát trước"
                            + " correction.");
    }

    boolean locked(LocalDate date, Long reopenedPeriod, Long employee) {
        boolean correctionProtocol=(Boolean)em.createNativeQuery("select to_regprocedure('payroll_snapshot_is_binding(bigint)') is not null").getSingleResult();
        return (Boolean)
                em.createNativeQuery(
                                """
select exists(select 1 from attendance_periods p where p.period_span @> cast(:date as date)
    and (cast(:employee as bigint) is null
        or not exists(select from attendance_finalized_days d join attendance_period_versions v
            on v.id=d.period_version_id where d.period_id=p.id and v.version_no=p.current_finalized_version_no)
        or exists(select from attendance_finalized_days d where d.period_id=p.id
            and d.employee_id=:employee and d.work_date=:date)
        or not exists(select from employee_schedule_assignments a
            left join current_schedule_source_corrections c on c.employee_id=a.employee_id and c.work_date=:date
            join attendance_cycle_schedules s on s.schedule_id=coalesce(c.schedule_id,a.schedule_id)
                and s.effective_period @> cast(:date as date)
            where a.employee_id=:employee and a.effective_period @> cast(:date as date) and s.cycle_id<>p.cycle_id))
    and (p.state='FINALIZED' or exists(select 1 from attendance_period_versions v where v.period_id=p.id and v.sealed
        and not exists(select from attendance_period_reopens r where p.id=cast(:reopened as bigint)
            and p.state in ('REOPENED','REVIEWING') and r.period_id=p.id
            and r.version_no=v.version_no and r.reopened_at>=v.finalized_at))))
    or exists(select 1 from payroll_periods p where p.period_span @> cast(:date as date)
        and (p.status<>'OPEN' or exists(select 1 from payroll_source_snapshots s where s.period_id=p.id and payroll_snapshot_is_binding(s.id))))
""".replace("payroll_snapshot_is_binding(s.id)",correctionProtocol?"payroll_snapshot_is_binding(s.id)":"s.sealed"),
                                Boolean.class)
                        .setParameter("date", date)
                        .setParameter("reopened", reopenedPeriod)
                        .setParameter("employee", employee)
                        .getSingleResult();
    }

    private void revalidate(
            String username,
            Long employee,
            LocalDate date,
            EmployeeIdentityService.BusinessDateContext before) {
        authorize(username, employee, date);
        checkBusiness(before);
        businessTime.lockSettingsAt(date, clock);
    }

    private void checkBusiness(EmployeeIdentityService.BusinessDateContext before) {
        var after = businessTime.lockBusinessDate(clock);
        if (!before.settingsId().equals(after.settingsId()) || !before.date().equals(after.date()))
            throw stale();
    }

    private void audit(
            AuthorizationService.Access access,
            String action,
            String type,
            Long id,
            String reason,
            Map<String, String> values) {
        UserAccount actor = em.getReference(UserAccount.class, access.accountId());
        AuditLog audit = new AuditLog();
        audit.setActor(actor);
        audit.setActorUsername(actor.getUsername());
        audit.setAction(action);
        audit.setEntityType(type);
        audit.setEntityId(id);
        audit.setReason(TextNormalizer.required(reason));
        audit.setAfterData(new AuditData(1, values));
        audit.setOccurredAt(LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        em.persist(audit);
    }

    private void finite(LocalDate date) {
        if (date.getYear() < 1 || date.getYear() > 9999)
            throw new BusinessRuleException("Ngày correction phải hữu hạn.");
    }

    private static ConflictException stale() {
        return new ConflictException(
                "Source revision/tập ảnh hưởng đã thay đổi. Vui lòng tải lại.");
    }
}
