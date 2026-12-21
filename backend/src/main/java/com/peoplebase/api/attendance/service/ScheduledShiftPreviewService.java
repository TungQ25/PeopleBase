package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.*;
import com.peoplebase.api.attendance.entity.*;
import com.peoplebase.api.attendance.enums.AttendanceSlot;
import com.peoplebase.api.attendance.repository.*;
import com.peoplebase.api.attendance.repository.SchedulePreviewSourceRepository.*;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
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
public class ScheduledShiftPreviewService {
    public static final String PREVIEW = "attendance.preview_schedule";
    public static final String PREVIEW_PROTECTED = "attendance.preview_schedule_protected";
    public static final String VIEW_SOURCE = "attendance.view_schedule_source";
    public static final String VIEW_SOURCE_PROTECTED = "attendance.view_schedule_source_protected";
    public static final int MAX_DAYS = 366; // Response/resource limit, never an automatic generation horizon.
    private final SchedulePreviewSourceRepository sources;
    private final WorkScheduleDayRepository patterns;
    private final ShiftRevisionRepository revisions;
    private final WorkCalendarRepository calendar;
    private final AssignmentIssueRepository issues;
    private final ScheduleCorrectionRepository corrections;
    private final EmployeeRepository employees;
    private final AuthorizationService authorization;
    private final EmployeeIdentityService businessTime;
    private final Clock clock;

    /** New read-only snapshot even when called from an outer writer or READ COMMITTED transaction. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, propagation = Propagation.REQUIRES_NEW)
    public SchedulePreview preview(Long employeeId, @NotNull @Valid PreviewRequest request, String username) {
        return project(employeeId, request, username, PREVIEW, PREVIEW_PROTECTED, true);
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ,propagation=Propagation.REQUIRES_NEW)
    public SchedulePreview effective(Long employeeId,@NotNull @Valid PreviewRequest request,String username) {
        var result=project(employeeId,request,username,VIEW_SOURCE,VIEW_SOURCE_PROTECTED,false);
        return new SchedulePreview("EFFECTIVE_SOURCES",result.employeeId(),result.from(),result.to(),result.checkedAt(),result.businessDate(),result.clockSettingsId(),result.clockTimezone(),result.days());
    }

    /** Recompute inside a command's transaction after its locks; never consume an advisory preview. */
    SchedulePreview project(Long employeeId, PreviewRequest request, String username,
                            String permission, String protectedPermission, boolean futureOnly) {
        return project(employeeId, request, username, permission, protectedPermission, futureOnly, true);
    }

    SchedulePreview project(Long employeeId, PreviewRequest request, String username,
                            String permission, String protectedPermission, boolean futureOnly, boolean organizationOnly) {
        return project(employeeId,request,authorization.access(username),permission,protectedPermission,futureOnly,organizationOnly);
    }

    /** Read schedule facts for Leave without requiring Attendance access or returning them to another employee. */
    public SchedulePreview personalLeave(PreviewRequest request, AuthorizationService.Access actor) {
        Long employeeId = actor.employeeId();
        if (employeeId == null || !authorization.canSelf(actor,"leave.view",employeeId)) throw AuthorizationService.denied();
        return project(employeeId,request,actor,"leave.view","leave.view_protected",false,false);
    }

    private SchedulePreview project(Long employeeId, PreviewRequest request, AuthorizationService.Access access,
                                    String permission, String protectedPermission, boolean futureOnly, boolean organizationOnly) {
        validate(request);
        if (organizationOnly) authorization.requireOrganization(access, permission);
        SortedSet<LocalDate> dates = new TreeSet<>(sources.authorityDates(employeeId, request.from(), request.to()));
        dates.add(request.from()); dates.add(request.to().minusDays(1));
        for (var date : dates)
            if (!authorization.canEmployee(access, permission, protectedPermission, employeeId, date)) throw AuthorizationService.denied();
        Employee employee = employees.findById(employeeId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy Employee."));
        Instant checkedAt = clock.instant();
        var business = businessTime.businessDateContext(Clock.fixed(checkedAt, ZoneOffset.UTC));
        if (futureOnly && !request.from().isAfter(business.date()))
            throw new BusinessRuleException("Phần preview khởi tạo chỉ nhận khoảng ngày trong tương lai.");

        var assignments = sources.assignments(employeeId, request.from(), request.to());
        var corrected = corrections.current(employeeId,request.from(),request.to());
        var pendingCorrections = corrections.pending(employeeId,request.from(),request.to());
        var staleReconciliations = corrections.staleReconciliations(employeeId,request.from(),request.to());
        var scheduleIds = java.util.stream.Stream.concat(assignments.stream().map(EmployeeScheduleAssignment::getScheduleId),
                corrected.stream().map(ScheduleCorrectionRepository.CorrectionSource::getScheduleId)).distinct().toList();
        var days = scheduleIds.isEmpty() ? List.<WorkScheduleDay>of() : patterns.findDays(scheduleIds);
        var shiftIds = days.stream().map(WorkScheduleDay::getShiftId).distinct().toList();
        var shiftRevisions = shiftIds.isEmpty() ? List.<ShiftRevision>of() : revisions.findByShiftIdInOrderByShiftIdAscRevisionNoAsc(shiftIds);
        var inclusions = scheduleIds.isEmpty() ? List.<AttendanceCycleSchedule>of() : sources.inclusions(scheduleIds, request.from(), request.to());
        var assignmentIds = assignments.stream().map(EmployeeScheduleAssignment::getId).toList();
        var configurationIssues = assignmentIds.isEmpty() ? List.<AttendanceIssue>of()
                : issues.findByScheduleAssignmentIdInAndCodeOrderByIdAsc(assignmentIds, AttendanceIssue.Code.ATTENDANCE_CYCLE_CONFIGURATION_ISSUE);
        var settings = sources.settings(request.from(), request.to());
        var holidays = calendar.states(request.from(), request.to()).stream().filter(WorkCalendarRepository.CalendarState::getActive).toList();
        var statuses = sources.statuses(employeeId, request.from(), request.to());
        var plans = sources.plans(employeeId);
        var resignations = plans.stream().filter(p -> "RESIGNATION".equals(p.getType())).toList();
        var joins = sources.joinHistory(employeeId);
        var stored = sources.stored(employeeId, request.from(), request.to());
        List<DayPreview> output = new ArrayList<>();
        for (LocalDate date = request.from(); date.isBefore(request.to()); date = date.plusDays(1)) {
            final LocalDate day = date;
            var correction=corrected.stream().filter(c->c.getWorkDate().equals(day)).findFirst().orElse(null);
            var pinnedRevisions=correction==null?List.<Long>of():corrections.revisionIds(correction.getId());
            List<Diagnostic> diagnostics = new ArrayList<>();
            List<String> contexts = new ArrayList<>();
            var assigned = assignments.stream().filter(a -> covers(a.getEffectiveFrom(), a.getEffectiveTo(), day)).toList();
            EmployeeScheduleAssignment assignment = assigned.size() == 1 ? assigned.getFirst() : null;
            if (assignment == null) add(diagnostics, assigned.isEmpty() ? "ASSIGNMENT_MISSING" : "ASSIGNMENT_AMBIGUOUS", null, null);
            var daySettings = settings.stream().filter(s -> covers(s.getEffectiveFrom(), s.getEffectiveTo(), day)
                    && s.getApprovedAt() != null && !s.getApprovedAt().isAfter(checkedAt)).toList();
            SettingsSource setting = daySettings.size() == 1 ? new SettingsSource(daySettings.getFirst().getId(), daySettings.getFirst().getBusinessTimezone()) : null;
            if (setting == null) add(diagnostics, daySettings.isEmpty() ? "APPROVED_SETTINGS_MISSING" : "SETTINGS_AMBIGUOUS", null, null);
            var holiday = holidays.stream().filter(h -> h.getDate().equals(day)).findFirst().orElse(null);
            CalendarSource calendarSource = holiday == null ? null : new CalendarSource(holiday.getId(), holiday.getDayType());
            if (holiday != null) contexts.add("HOLIDAY");
            if (correction!=null) {
                contexts.add("SOURCE_CORRECTED"); contexts.remove("HOLIDAY");
                setting=new SettingsSource(correction.getSettingsId(),correction.getTimezone());
                calendarSource=correction.getCalendarId()==null?null:new CalendarSource(correction.getCalendarId(),correction.getCalendarType());
                if (calendarSource!=null) contexts.add("HOLIDAY");
            }
            var employment = employment(employee, day, statuses, plans, resignations, joins, contexts, diagnostics);

            Long effectiveSchedule=correction!=null?correction.getScheduleId():assignment==null?null:assignment.getScheduleId();
            var pattern = assignment == null ? List.<WorkScheduleDay>of() : days.stream()
                    .filter(d -> d.getId().getScheduleId().equals(effectiveSchedule) && d.getId().getWeekday() == day.getDayOfWeek().getValue()).toList();
            String patternContext = day.getDayOfWeek() == DayOfWeek.SUNDAY ? "SUNDAY_OFF"
                    : assignment == null ? "ASSIGNMENT_UNRESOLVED" : pattern.isEmpty() ? "PATTERN_OFF" : "CONFIGURED_PATTERN";
            List<Candidate> candidates = new ArrayList<>();
            if (day.getDayOfWeek() != DayOfWeek.SUNDAY) {
                for (var item : pattern) {
                    var available = shiftRevisions.stream().filter(r -> r.getShiftId().equals(item.getShiftId())
                            && covers(r.getEffectiveFrom(), r.getEffectiveTo(), day)
                            && (correction==null || pinnedRevisions.contains(r.getId()))).toList();
                    ShiftRevision revision = available.size() == 1 ? available.getFirst() : null;
                    if (revision == null) add(diagnostics, available.isEmpty() ? "SHIFT_REVISION_MISSING" : "SHIFT_REVISION_AMBIGUOUS", item.getId().getSlot(), item.getShiftId());
                    candidates.add(new Candidate(item.getId().getSlot(), item.getShiftId(), revision == null ? null : revision(revision)));
                }
            }
            CycleSource cycle = null;
            if (assignment != null) {
                var coverage = inclusions.stream().filter(i -> i.getScheduleId().equals(effectiveSchedule)
                        && covers(i.getEffectiveFrom(), i.getEffectiveTo(), day)
                        && (correction==null || correction.getInclusionId().equals(i.getId()))).toList();
                if (coverage.size() == 1) {
                    var row = coverage.getFirst(); cycle = new CycleSource(row.getCycleId(), row.getId(), row.getEffectiveFrom(), row.getEffectiveTo());
                } else add(diagnostics, coverage.isEmpty() ? "CYCLE_COVERAGE_MISSING" : "CYCLE_COVERAGE_AMBIGUOUS", null, assignment.getId());
            }
            var dayIssues = assignment == null ? List.<IssueSource>of() : configurationIssues.stream()
                    .filter(i -> i.getScheduleAssignmentId().equals(assignment.getId()))
                    .map(i -> new IssueSource(i.getId(), i.getPeriodId(), i.getState().name(), Boolean.TRUE.equals(i.getBlocking()),
                            i.getResolution() == null ? null : i.getResolution().name())).toList();
            for (var issue : dayIssues)
                if (issue.blocking() && "OPEN".equals(issue.state())) add(diagnostics, "OPEN_CONFIGURATION_ISSUE", null, issue.id());
            var pendingIssueIds = pendingCorrections.stream().filter(i -> i.getWorkDate().equals(day)).map(ScheduleCorrectionRepository.PendingIssue::getIssueId).toList();
            for (var issueId : pendingIssueIds) add(diagnostics, "PENDING_SOURCE_RECONCILIATION", null, issueId);
            if (staleReconciliations.contains(day)) add(diagnostics, "STALE_SOURCE_RECONCILIATION", null, correction.getId());
            final var selectedSettings=setting; final var selectedCalendar=calendarSource;
            List<StoredShift> storedSources = stored.stream().filter(s -> s.getWorkDate().equals(day)).map(s -> {
                Boolean matches = matches(s, assignment, selectedSettings, selectedCalendar, candidates);
                if (correction!=null) matches=false; // Base rows are history once a whole-day source is superseded.
                if (correction==null && Boolean.FALSE.equals(matches)) add(diagnostics, "STORED_SOURCE_DIFFERS", s.getSlot(), s.getId());
                else if (correction==null && matches == null) add(diagnostics, "STORED_SOURCE_UNRESOLVED", s.getSlot(), s.getId());
                return new StoredShift(s.getId(), s.getSlot(), s.getRevisionNo(), s.getScheduleAssignmentId(), s.getScheduleId(),
                        s.getShiftId(), s.getShiftRevisionId(), s.getOrganizationSettingsId(), s.getBusinessTimezone(), s.getCalendarDayId(), matches);
            }).toList();
            output.add(new DayPreview(day, patternContext, assignment == null ? null : assignment.getId(),
                    effectiveSchedule, setting, calendarSource, employment, List.copyOf(contexts), cycle,
                    dayIssues, List.copyOf(candidates), storedSources, List.copyOf(diagnostics),correction==null?null:correction.getId(),correction==null?0:correction.getRevisionNo(),pendingIssueIds));
        }
        return new SchedulePreview("PREVIEW_ONLY", employeeId, request.from(), request.to(), checkedAt,
                business.date(), business.settingsId(), business.timezone(), List.copyOf(output));
    }

    private EmploymentSource employment(Employee employee, LocalDate day, List<StatusSource> statuses, List<PlanSource> plans,
            List<PlanSource> resignations, List<Long> joins, List<String> contexts, List<Diagnostic> diagnostics) {
        if (employee.getActualJoinDate() == null) contexts.add("ACTUAL_JOIN_UNCONFIRMED");
        else {
            if (day.isBefore(employee.getActualJoinDate())) contexts.add("BEFORE_ACTUAL_JOIN");
            if (joins.size() != 1) add(diagnostics, "JOIN_CONFIRMATION_HISTORY_UNRESOLVED", null, employee.getId());
        }
        if (employee.getOnboardingClosedAt() != null) contexts.add("ONBOARDING_CLOSED");
        var found = statuses.stream().filter(s -> covers(s.getEffectiveFrom(), s.getEffectiveTo(), day)).toList();
        StatusSource status = found.size() == 1 ? found.getFirst() : null;
        if (status == null) add(diagnostics, found.isEmpty() ? "STATUS_SOURCE_MISSING" : "STATUS_SOURCE_AMBIGUOUS", null, null);
        else {
            if ("TEMPORARILY_INACTIVE".equals(status.getStatus())) contexts.add("TEMPORARILY_INACTIVE");
            if ("RESIGNED".equals(status.getStatus())) contexts.add("RESIGNED");
            if (status.getRequestId() != null && plans.stream().noneMatch(p -> p.getId().equals(status.getRequestId())))
                add(diagnostics, "STATUS_REQUEST_UNAPPROVED", null, status.getRequestId());
        }
        PlanSource resignation = resignations.size() == 1 ? resignations.getFirst() : null;
        if (resignations.size() > 1 || (resignation != null && resignation.getLastWorkingDate() == null))
            add(diagnostics, "APPROVED_LWD_UNRESOLVED", null, null);
        if (resignation != null && resignation.getLastWorkingDate() != null && day.isAfter(resignation.getLastWorkingDate())) {
            contexts.add("AFTER_APPROVED_LWD");
            if (status == null || !"RESIGNED".equals(status.getStatus()) || !resignation.getId().equals(status.getRequestId()))
                add(diagnostics, "RESIGNATION_NOT_APPLIED", null, resignation.getId());
        }
        for (var plan : plans) {
            if ("PERSONNEL_CHANGE".equals(plan.getType()) && "APPROVED".equals(plan.getState())
                    && (plan.getEffectiveDate() == null || !day.isBefore(plan.getEffectiveDate())))
                add(diagnostics, "UNPUBLISHED_PERSONNEL_CHANGE", null, plan.getId());
            if (!"TEMPORARY_INACTIVE".equals(plan.getType())) continue;
            if (plan.getStartDate() == null || plan.getEndDate() == null) { add(diagnostics, "INACTIVE_SOURCE_MISSING", null, plan.getId()); continue; }
            LocalDate end = plan.getActualEndDate() == null ? plan.getEndDate() : plan.getActualEndDate();
            if (!day.isBefore(plan.getStartDate()) && !day.isAfter(end)
                    && (status == null || !"TEMPORARILY_INACTIVE".equals(status.getStatus()) || !plan.getId().equals(status.getRequestId())))
                add(diagnostics, "UNPUBLISHED_INACTIVE_PLAN", null, plan.getId());
            if (day.isAfter(plan.getEndDate()) && plan.getReturnDate() == null)
                add(diagnostics, "RETURN_NOT_CONFIRMED", null, plan.getId());
            if (status != null && "ACTIVE".equals(status.getStatus()) && plan.getId().equals(status.getRequestId())
                    && (plan.getReturnDate() == null || !status.getEffectiveFrom().equals(plan.getReturnDate())))
                add(diagnostics, "RETURN_SOURCE_UNCONFIRMED", null, plan.getId());
        }
        return new EmploymentSource(employee.getActualJoinDate(), joins.size() == 1 ? joins.getFirst() : null,
                status == null ? null : status.getId(), status == null ? null : status.getStatus(), status == null ? null : status.getRequestId(),
                resignation == null ? null : resignation.getId(), resignation == null ? null : resignation.getLastWorkingDate());
    }

    private Boolean matches(ScheduledShift stored, EmployeeScheduleAssignment assignment, SettingsSource settings,
                            CalendarSource calendar, List<Candidate> candidates) {
        if (assignment == null || settings == null) return null;
        var candidate = candidates.stream().filter(c -> c.slot() == stored.getSlot()).findFirst().orElse(null);
        if (candidate != null && candidate.revision() == null) return null;
        return candidate != null && stored.getScheduleAssignmentId().equals(assignment.getId()) && stored.getScheduleId().equals(assignment.getScheduleId())
                && stored.getShiftId().equals(candidate.shiftId()) && stored.getShiftRevisionId().equals(candidate.revision().id())
                && stored.getOrganizationSettingsId().equals(settings.id()) && stored.getBusinessTimezone().equals(settings.timezone())
                && Objects.equals(stored.getCalendarDayId(), calendar == null ? null : calendar.id());
    }
    private RevisionSource revision(ShiftRevision r) {
        return new RevisionSource(r.getId(), r.getRevisionNo(), r.getEffectiveFrom(), r.getEffectiveTo(), r.getStartTime(), r.getEndTime(),
                r.getCheckinFrom(), r.getCheckinTo(), r.getCheckoutFrom(), r.getCheckoutTo(), r.getLateGraceMinutes(), r.getEarlyGraceMinutes());
    }
    private boolean covers(LocalDate from, LocalDate to, LocalDate date) { return !date.isBefore(from) && (to == null || date.isBefore(to)); }
    private void add(List<Diagnostic> diagnostics, String code, AttendanceSlot slot, Long source) { diagnostics.add(new Diagnostic(code, slot, source)); }
    private void validate(PreviewRequest request) {
        for (var date : List.of(request.from(), request.to()))
            if (date.getYear() < 1 || date.getYear() > 9999) throw new BusinessRuleException("Ngày phải hữu hạn, định dạng YYYY-MM-DD.");
        long days = ChronoUnit.DAYS.between(request.from(), request.to());
        if (days <= 0 || days > MAX_DAYS) throw new BusinessRuleException("Khoảng preview phải từ 1 đến " + MAX_DAYS + " ngày, to không bao gồm.");
    }
}
