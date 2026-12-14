package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendanceCycleDtos.InclusionResponse;
import com.peoplebase.api.attendance.dto.CycleConfigurationRepairDtos.*;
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
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.employee.service.EmployeeIdentityService.BusinessDateContext;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CycleConfigurationRepairService {
    public static final String REPAIR = "attendance.repair_cycle_configuration";
    public static final String REPAIR_PROTECTED = "attendance.repair_cycle_configuration_protected";
    private final AssignmentIssueRepository issues;
    private final EmployeeScheduleAssignmentRepository assignments;
    private final AttendanceCycleRepository cycles;
    private final AttendanceCycleScheduleRepository inclusions;
    private final CycleRepairSourceRepository sources;
    private final AssignmentSourceRepository employeeSources;
    private final WorkScheduleDayRepository patterns;
    private final ShiftRevisionRepository shiftRevisions;
    private final ScheduleAssignmentEmployeeLock employeeLock;
    private final AttendanceCycleScheduleLock scheduleLock;
    private final EmployeeRepository employees;
    private final UserAccountRepository accounts;
    private final AuthorizationService authorization;
    private final EmployeeIdentityService businessTime;
    private final Clock clock;
    private final EntityManager em;

    /** An advisory snapshot only: no writes, row locks, or reusable approval token. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public RepairPreview preview(@NotNull @Valid RepairRequest request, String username) {
        validate(request);
        var access = requireAccess(username);
        return analyze(request, anchor(request.issueId(), access), access, false).preview();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RepairResponse repair(@NotNull @Valid RepairRequest request, String username) {
        validate(request);
        if (request.reason() == null || request.reason().isBlank())
            throw new BusinessRuleException("Cần nhập Reason để sửa cấu hình và resolve issue.");
        String reason = TextNormalizer.required(request.reason());
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var access = requireAccess(username);
        accounts.lockById(access.accountId()).orElseThrow(AuthorizationService::denied);
        Anchor anchor = anchor(request.issueId(), access);
        if (!request.effectiveTo().isAfter(anchor.assignment().getEffectiveFrom()))
            throw new BusinessRuleException("Ngày kết thúc phải sau ngày bắt đầu assignment.");
        List<AffectedAssignment> before = impacts(anchor.assignment(), request.effectiveTo());
        List<Long> employeeIds = before.stream().map(AffectedAssignment::employeeId).distinct().sorted().toList();
        employeeLock.lockAll(employeeIds);
        lockEmployeeSources("employee_assignments", "employee_id", employeeIds);
        lockEmployeeSources("manager_assignments", "manager_id", employeeIds);
        lockEmployeeSources("employee_status_periods", "employee_id", employeeIds);
        scheduleLock.lockAll(List.of(anchor.assignment().getScheduleId()));
        // Explicit source locks also protect closure of existing dated rows.
        for (var row : before) lock("employee_schedule_assignments", row.assignmentId(), "share");
        if (request.cycleId() != null) lock("attendance_cycles", request.cycleId(), "share");
        for (var row : sources.coverage(anchor.assignment().getScheduleId(), anchor.assignment().getEffectiveFrom(), request.effectiveTo()))
            lock("attendance_cycle_schedules", row.getId(), "share");
        lock("attendance_issues", request.issueId(), "update");
        em.refresh(anchor.issue());
        em.refresh(anchor.assignment());
        if (!before.equals(impacts(anchor.assignment(), request.effectiveTo())))
            throw new ConflictException("Tập assignment bị ảnh hưởng đã thay đổi. Vui lòng thực hiện lại.");
        for (Long id : before.stream().map(AffectedAssignment::employeeId).distinct().toList())
            em.refresh(employees.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy Employee nguồn.")));

        Decision decision = analyze(request, anchor, requireAccess(username), true);
        decision = revalidate(decision, request, username);
        var current = requireAccess(username);
        AttendanceCycle cycle = decision.cycle();
        if (cycle == null) {
            NewCycle input = request.newCycle();
            cycle = new AttendanceCycle();
            cycle.setCode(TextNormalizer.code(input.code()));
            cycle.setRevisionNo(1);
            cycle.setStartDay(input.startDay()); cycle.setEndDay(input.endDay()); cycle.setEndMonthOffset(input.endMonthOffset());
            cycle.setEffectiveFrom(anchor.assignment().getEffectiveFrom()); cycle.setEffectiveTo(request.effectiveTo());
            cycle.setOrganizationSettingsId(decision.preview().sourceSettings().getFirst().settingsId());
            cycle.setBusinessTimezone(decision.preview().sourceSettings().getFirst().timezone());
            cycle.setCreatedById(current.accountId());
            cycles.save(cycle);
        }
        InclusionResponse inclusion = decision.preview().existingInclusion();
        if (inclusion == null) {
            AttendanceCycleSchedule row = new AttendanceCycleSchedule();
            row.setCycleId(cycle.getId()); row.setScheduleId(anchor.assignment().getScheduleId());
            row.setEffectiveFrom(anchor.assignment().getEffectiveFrom()); row.setEffectiveTo(request.effectiveTo());
            inclusions.save(row);
            inclusion = new InclusionResponse(row.getId(), row.getScheduleId(), row.getEffectiveFrom(), row.getEffectiveTo());
        }
        AttendanceIssue issue = anchor.issue();
        if (decision.business().checkedAt().isBefore(issue.getCreatedAt()))
            throw new ConflictException("Clock đang trước thời điểm tạo issue; cần đối chiếu nguồn thời gian.");
        issue.setState(AttendanceIssue.State.RESOLVED);
        issue.setResolution(AttendanceIssue.Resolution.SOURCE_RESOLVED);
        issue.setResolutionReason(reason); issue.setResolvedById(current.accountId());
        issue.setResolvedAt(decision.business().checkedAt());
        audit(decision, cycle.getId(), inclusion, current.accountId(), reason);
        em.flush();
        return new RepairResponse(decision.preview(), cycle.getId(), inclusion, issue.getState().name(),
                issue.getResolution().name(), issue.getResolutionReason(), issue.getResolvedById(), issue.getResolvedAt());
    }

    private Decision analyze(RepairRequest request, Anchor anchor, AuthorizationService.Access access, boolean locking) {
        var a = anchor.assignment(); var issue = anchor.issue();
        requireDate(a.getEffectiveFrom());
        if (!request.effectiveTo().isAfter(a.getEffectiveFrom()))
            throw new BusinessRuleException("Ngày kết thúc phải sau ngày bắt đầu assignment.");
        var coverage = sources.coverage(a.getScheduleId(), a.getEffectiveFrom(), request.effectiveTo());
        boolean reuses = coverage.size() == 1 && coverage.getFirst().getCycleId().equals(request.cycleId())
                && !coverage.getFirst().getEffectiveFrom().isAfter(a.getEffectiveFrom())
                && (coverage.getFirst().getEffectiveTo() == null || !coverage.getFirst().getEffectiveTo().isBefore(request.effectiveTo()));
        List<AffectedAssignment> all = impacts(a, request.effectiveTo());
        List<AffectedAssignment> affected = reuses ? all.stream().filter(i -> i.assignmentId().equals(a.getId())).toList() : all;
        // Check the whole affected scope before reporting source facts about any Employee.
        authorize(access, affected);
        if (issue.getCode() != AttendanceIssue.Code.ATTENDANCE_CYCLE_CONFIGURATION_ISSUE
                || issue.getState() != AttendanceIssue.State.OPEN || !Boolean.TRUE.equals(issue.getBlocking())
                || issue.getPeriodId() != null || issue.getScheduledShiftId() != null || issue.getLogId() != null
                || issue.getResultId() != null || issue.getMissingRequestId() != null || issue.getLeaveRequestId() != null
                || issue.getLeaveConflictMatchId() != null || issue.getOvertimeMatchId() != null
                || !issue.getEmployeeId().equals(a.getEmployeeId()) || !issue.getCreatedById().equals(a.getCreatedById()))
            throw new ConflictException("Chỉ hỗ trợ missing-Cycle issue OPEN do command gán/đổi lịch, chưa gắn Period/nguồn khác.");
        if (!sources.hasOrigin(issue.getId(), a.getId(), a.getEmployeeId(), a.getScheduleId(), a.getCreatedById(), a.getEffectiveFrom()))
            throw new ConflictException("Không có audit gán/đổi lịch trỏ đúng issue, assignment và ngày đã kiểm coverage.");
        requireDate(a.getEffectiveFrom());
        var business = locking ? businessTime.lockBusinessDate(clock) : businessTime.businessDateContext(clock);
        if (a.getEffectiveFrom().isBefore(business.date()) || !request.effectiveTo().isAfter(a.getEffectiveFrom())
                || (a.getEffectiveTo() != null && request.effectiveTo().isAfter(a.getEffectiveTo())))
            throw new BusinessRuleException("Repair cần khoảng hữu hạn chưa qua ngày bắt đầu assignment.");
        Employee employee = employees.findById(a.getEmployeeId()).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy Employee nguồn."));
        if (employee.getActualJoinDate() == null || employee.getActualJoinDate().isAfter(business.date())
                || employee.getOnboardingClosedAt() != null
                || (employee.getStatus() != EmployeeStatus.ACTIVE && employee.getStatus() != EmployeeStatus.TEMPORARILY_INACTIVE))
            throw new ConflictException("Nguồn Employee không còn thuộc phạm vi gán lịch khởi tạo.");
        var lwd = employeeSources.approvedLastWorkingDates(a.getEmployeeId());
        if (lwd.size() > 1 || lwd.stream().anyMatch(r -> r.getLastWorkingDate() == null || a.getEffectiveFrom().isAfter(r.getLastWorkingDate())))
            throw new ConflictException("Nguồn Last Working Date không cho phép repair khởi tạo tại ngày này.");

        AttendanceCycle cycle = request.cycleId() == null ? null : cycles.findById(request.cycleId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy Cycle được chọn."));
        if (cycle != null) {
            if (locking) em.refresh(cycle);
            if (a.getEffectiveFrom().isBefore(cycle.getEffectiveFrom())
                    || (cycle.getEffectiveTo() != null && request.effectiveTo().isAfter(cycle.getEffectiveTo())))
                throw new BusinessRuleException("Khoảng repair phải nằm trong Cycle đã chọn.");
        } else if (cycles.existsByCode(TextNormalizer.code(request.newCycle().code())))
            throw new ConflictException("Code Cycle đã có; chọn Cycle hiện hữu, không tự tạo revision thay thế.");

        InclusionResponse existing = null;
        if (!coverage.isEmpty()) {
            var row = coverage.getFirst();
            if (coverage.size() != 1 || !row.getCycleId().equals(request.cycleId())
                    || row.getEffectiveFrom().isAfter(a.getEffectiveFrom())
                    || (row.getEffectiveTo() != null && row.getEffectiveTo().isBefore(request.effectiveTo())))
                throw new ConflictException("Inclusion đã có giao khoảng; không sửa, nối hoặc cắt nguồn trong repair khởi tạo.");
            existing = new InclusionResponse(row.getId(), a.getScheduleId(), row.getEffectiveFrom(), row.getEffectiveTo());
        }
        for (var impact : affected)
            if (sources.hasUnpublishedPlan(impact.employeeId(), impact.effectiveFrom(), impact.effectiveTo()))
                throw new ConflictException("Có kế hoạch nguồn đã duyệt chưa publish trong khoảng tác động; cần đối chiếu trước repair.");
        List<SourceSettings> settings = settings(a.getEffectiveFrom(), request.effectiveTo(), locking);
        requireUnstarted(a.getScheduleId(), a.getEffectiveFrom(), business, settings.getFirst().timezone());
        List<Long> employeeIds = affected.stream().map(AffectedAssignment::employeeId).distinct().sorted().toList();
        if (sources.hasUsage(a.getScheduleId(), employeeIds, a.getEffectiveFrom(), request.effectiveTo())
                || (cycle != null && sources.hasPeriod(cycle.getId(), a.getEffectiveFrom(), request.effectiveTo()))
                || sources.hasLockedPayroll(a.getEffectiveFrom(), request.effectiveTo()))
            throw new ConflictException("Đã có nguồn, Attendance Period hoặc scope Payroll khóa trong khoảng; cần correction riêng.");
        ZoneId cycleZone = ZoneId.of(cycle == null ? settings.getFirst().timezone() : cycle.getBusinessTimezone());
        for (var slice : settings) {
            Instant from = earliest(slice.effectiveFrom(), ZoneId.of(slice.timezone()), cycleZone);
            Instant to = latest(slice.effectiveTo(), ZoneId.of(slice.timezone()), cycleZone);
            if (sources.hasEvidence(employeeIds, from, to))
                throw new ConflictException("Đã có raw/revised evidence trong khoảng nguồn bị ảnh hưởng.");
        }
        var preview = new RepairPreview(issue.getId(), a.getId(), a.getEmployeeId(), a.getScheduleId(),
                a.getEffectiveFrom(), request.effectiveTo(), request.cycleId(), request.newCycle(), existing,
                cycle == null, existing == null, affected, settings);
        return new Decision(anchor, cycle, business, preview);
    }

    private List<AffectedAssignment> impacts(EmployeeScheduleAssignment anchor, LocalDate to) {
        return sources.impacts(anchor.getScheduleId(), anchor.getEffectiveFrom(), to).stream().map(row ->
                new AffectedAssignment(row.getAssignmentId(), row.getEmployeeId(),
                        row.getEffectiveFrom().isBefore(anchor.getEffectiveFrom()) ? anchor.getEffectiveFrom() : row.getEffectiveFrom(),
                        row.getEffectiveTo() == null || row.getEffectiveTo().isAfter(to) ? to : row.getEffectiveTo())).toList();
    }

    private void authorize(AuthorizationService.Access access, List<AffectedAssignment> affected) {
        for (var row : affected) {
            SortedSet<LocalDate> dates = new TreeSet<>(sources.authorityDates(row.employeeId(), row.effectiveFrom(), row.effectiveTo()));
            dates.add(row.effectiveFrom()); dates.add(row.effectiveTo().minusDays(1));
            for (var date : dates)
                if (!authorization.canEmployee(access, REPAIR, REPAIR_PROTECTED, row.employeeId(), date)) throw AuthorizationService.denied();
        }
    }

    List<SourceSettings> settings(LocalDate from, LocalDate to, boolean locking) {
        List<LocalDate> dates = new ArrayList<>(); dates.add(from); dates.addAll(sources.settingsDates(from, to)); dates.add(to);
        List<SourceSettings> settings = new ArrayList<>();
        for (int index = 0; index < dates.size() - 1; index++) {
            var value = locking ? businessTime.lockSettingsAt(dates.get(index), clock) : businessTime.settingsAtDate(dates.get(index), clock);
            settings.add(new SourceSettings(dates.get(index), dates.get(index + 1), value.settingsId(), value.timezone()));
        }
        return List.copyOf(settings);
    }

    private Decision revalidate(Decision decision, RepairRequest request, String username) {
        var source = settings(decision.preview().effectiveFrom(), request.effectiveTo(), true);
        authorize(requireAccess(username), decision.preview().affectedAssignments());
        var before = businessTime.lockBusinessDate(clock);
        if (!before.settingsId().equals(decision.business().settingsId()) || !before.date().equals(decision.business().date())
                || !source.equals(decision.preview().sourceSettings()))
            throw new ConflictException("Settings hoặc ngày nghiệp vụ đã đổi. Vui lòng thực hiện lại.");
        requireUnstarted(decision.anchor().assignment().getScheduleId(), decision.preview().effectiveFrom(), before, source.getFirst().timezone());
        Decision afterWait = analyze(request, decision.anchor(), requireAccess(username), true);
        if (!afterWait.preview().equals(decision.preview()))
            throw new ConflictException("Nguồn repair đã thay đổi sau khi chờ Settings. Vui lòng thực hiện lại.");
        return new Decision(decision.anchor(), decision.cycle(), before, decision.preview());
    }

    void requireUnstarted(Long scheduleId, LocalDate from, BusinessDateContext business, String timezone) {
        if (!from.equals(business.date())) return;
        for (var day : patterns.findDays(List.of(scheduleId))) {
            if (day.getId().getWeekday() != from.getDayOfWeek().getValue()) continue;
            var available = shiftRevisions.findByShiftIdOrderByRevisionNoAsc(day.getShiftId()).stream()
                    .filter(r -> !from.isBefore(r.getEffectiveFrom())
                            && (r.getEffectiveTo() == null || from.isBefore(r.getEffectiveTo()))).toList();
            if (available.size() != 1)
                throw new ConflictException("Ca tại ngày repair thiếu exact Shift revision.");
            Instant start = from.atTime(available.getFirst().getStartTime()).atZone(ZoneId.of(timezone)).toInstant();
            if (!clock.instant().isBefore(start))
                throw new ConflictException("Ca tại ngày repair đã bắt đầu; cần correction cấu hình phù hợp.");
        }
    }

    private Anchor anchor(Long issueId, AuthorizationService.Access access) {
        var issue = issues.findById(issueId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy configuration issue."));
        if (issue.getScheduleAssignmentId() == null) throw new ConflictException("Issue không có nguồn assignment khởi tạo.");
        var assignment = assignments.findById(issue.getScheduleAssignmentId()).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy assignment nguồn."));
        if (!authorization.canEmployee(access, REPAIR, REPAIR_PROTECTED, issue.getEmployeeId(), assignment.getEffectiveFrom()))
            throw AuthorizationService.denied();
        return new Anchor(issue, assignment);
    }

    private void validate(RepairRequest request) {
        requireDate(request.effectiveTo());
        if ((request.cycleId() == null) == (request.newCycle() == null))
            throw new BusinessRuleException("Chọn đúng một Cycle hiện hữu hoặc cấu hình Cycle mới.");
        if (request.newCycle() != null) {
            var c = request.newCycle();
            if (TextNormalizer.code(c.code()).length() > 50 || (c.endMonthOffset() == 0 && c.endDay() != null && c.endDay() < c.startDay()))
                throw new BusinessRuleException("Code hoặc thứ tự marker Cycle mới không hợp lệ.");
        }
    }

    private AuthorizationService.Access requireAccess(String username) {
        var access = authorization.access(username);
        authorization.requireOrganization(access, AttendanceCycleService.MANAGE_CYCLE);
        authorization.requireOrganization(access, REPAIR);
        return access;
    }

    private void lock(String table, Long id, String mode) {
        // Table/mode are internal constants; values always remain bound parameters.
        if (em.createNativeQuery("select id from " + table + " where id=:id for " + mode, Long.class)
                .setParameter("id", id).getResultList().isEmpty()) throw new ResourceNotFoundException("Nguồn repair không còn tồn tại.");
    }

    private void lockEmployeeSources(String table, String column, List<Long> employeeIds) {
        em.createNativeQuery("select id from " + table + " where " + column + " in (:employees) order by id for share", Long.class)
                .setParameter("employees", employeeIds).getResultList();
    }

    private void requireDate(LocalDate date) {
        if (date.getYear() < 1 || date.getYear() > 9999) throw new BusinessRuleException("Ngày phải hữu hạn, định dạng YYYY-MM-DD.");
    }
    private Instant earliest(LocalDate date, ZoneId first, ZoneId second) {
        var a = date.atStartOfDay(first).toInstant(); var b = date.atStartOfDay(second).toInstant(); return a.isBefore(b) ? a : b;
    }
    private Instant latest(LocalDate date, ZoneId first, ZoneId second) {
        var a = date.atStartOfDay(first).toInstant(); var b = date.atStartOfDay(second).toInstant(); return a.isAfter(b) ? a : b;
    }

    private void audit(Decision decision, Long cycleId, InclusionResponse inclusion, Long actorId, String reason) {
        var p = decision.preview();
        var actor = em.getReference(UserAccount.class, actorId);
        AuditLog audit = new AuditLog(); audit.setActor(actor); audit.setActorUsername(actor.getUsername());
        audit.setAction("ATTENDANCE_CYCLE_CONFIGURATION_REPAIRED"); audit.setEntityType("AttendanceIssue"); audit.setEntityId(p.issueId());
        audit.setReason(reason); audit.setOccurredAt(LocalDateTime.ofInstant(decision.business().checkedAt(), ZoneOffset.UTC));
        audit.setBeforeData(new AuditData(1, Map.of("state", "OPEN", "issueId", p.issueId().toString())));
        Map<String, String> values = new LinkedHashMap<>();
        values.put("state", "RESOLVED"); values.put("resolution", "SOURCE_RESOLVED"); values.put("issueId", p.issueId().toString());
        values.put("assignmentId", p.assignmentId().toString()); values.put("scheduleId", p.scheduleId().toString());
        values.put("coverageCheckedOn", p.effectiveFrom().toString()); values.put("effectiveFrom", p.effectiveFrom().toString()); values.put("effectiveTo", p.effectiveTo().toString());
        values.put("cycleId", cycleId.toString()); values.put("inclusionId", inclusion.id().toString());
        values.put("inclusionRange", inclusion.effectiveFrom() + "/" + inclusion.effectiveTo());
        values.put("createdCycle", Boolean.toString(p.createsCycle())); values.put("createdInclusion", Boolean.toString(p.createsInclusion()));
        values.put("affectedAssignments", p.affectedAssignments().stream().map(i -> i.assignmentId() + ":" + i.employeeId() + ":" + i.effectiveFrom() + "/" + i.effectiveTo()).collect(Collectors.joining(",")));
        values.put("sourceSettings", p.sourceSettings().stream().map(s -> s.settingsId() + ":" + s.timezone() + ":" + s.effectiveFrom() + "/" + s.effectiveTo()).collect(Collectors.joining(",")));
        values.put("clockSettingsId", decision.business().settingsId().toString()); values.put("clockTimezone", decision.business().timezone());
        values.put("businessDate", decision.business().date().toString()); values.put("checkedAt", decision.business().checkedAt().toString());
        audit.setAfterData(new AuditData(1, values)); em.persist(audit);
    }

    private record Anchor(AttendanceIssue issue, EmployeeScheduleAssignment assignment) {}
    private record Decision(Anchor anchor, AttendanceCycle cycle, BusinessDateContext business, RepairPreview preview) {}
}
