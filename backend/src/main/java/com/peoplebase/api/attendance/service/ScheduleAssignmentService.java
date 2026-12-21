package com.peoplebase.api.attendance.service;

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
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.organization.entity.EmployeeAssignment;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Predicate;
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
public class ScheduleAssignmentService {
    public static final String MANAGE_ASSIGNMENT = "attendance.manage_assignment";
    public static final String MANAGE_PROTECTED = "attendance.manage_assignment_protected";
    private final EmployeeScheduleAssignmentRepository assignments;
    private final AssignmentIssueRepository issues;
    private final AssignmentSourceRepository sources;
    private final EmployeeRepository employees;
    private final ScheduleAssignmentEmployeeLock employeeLock;
    private final AttendanceCycleScheduleLock scheduleLock;
    private final UserAccountRepository accounts;
    private final AuthorizationService authorization;
    private final EmployeeIdentityService businessTime;
    private final Clock clock;
    private final EntityManager em;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public RosterPage roster(String search, Long departmentId, Long scheduleId, LocalDate effectiveOn,
                             int page, int size, String username) {
        var access = requireAccess(username);
        if (!access.has("employee.view")) throw AuthorizationService.denied();
        LocalDate day = effectiveOn == null ? access.date() : effectiveOn;
        requireDate(day);
        var cb = em.getCriteriaBuilder();
        var query = cb.createTupleQuery();
        var employee = query.from(Employee.class);
        var id = employee.<Long>get("id");
        var code = employee.<String>get("employeeCode");
        var first = employee.<String>get("firstName");
        var last = employee.<String>get("lastName");
        List<Predicate> filters = new ArrayList<>();
        filters.add(authorization.employeeScope(access, "employee.view", "employee.view_protected")
                .toPredicate(employee, query, cb));
        if (search != null && !search.isBlank()) {
            String pattern = "%" + search.strip().toLowerCase(Locale.ROOT)
                    .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
            filters.add(cb.or(cb.like(cb.lower(code), pattern, '!'),
                    cb.like(cb.lower(cb.concat(cb.concat(first, " "), last)), pattern, '!')));
        }
        if (departmentId != null) {
            var unit = query.subquery(Long.class);
            var placement = unit.from(EmployeeAssignment.class);
            unit.select(placement.get("id")).where(cb.equal(placement.get("employee"), employee),
                    cb.equal(placement.get("department").get("id"), departmentId),
                    cb.lessThanOrEqualTo(placement.get("effectiveFrom"), access.date()),
                    cb.or(cb.isNull(placement.get("effectiveTo")),
                            cb.greaterThan(placement.get("effectiveTo"), access.date())));
            filters.add(cb.exists(unit));
        }
        var people = em.createQuery(query.multiselect(id, code, first, last)
                .where(filters).orderBy(cb.asc(first), cb.asc(last), cb.asc(id))).getResultList();
        if (people.isEmpty()) return new RosterPage(List.of(), 0, page, size, access.date(), day);

        var effective = assignments.findEffectiveForEmployees(people.stream().map(row -> row.get(id)).toList(), day)
                .stream().collect(Collectors.toMap(EmployeeScheduleAssignment::getEmployeeId, row -> row));
        boolean coversProtected = access.hasOrganization(MANAGE_PROTECTED);
        Map<LocalDate, Set<Long>> protectedByDate = new HashMap<>();
        List<RosterEntry> visible = new ArrayList<>();
        for (var person : people) {
            Long employeeId = person.get(id);
            var row = effective.get(employeeId);
            if (scheduleId != null && (row == null || !scheduleId.equals(row.getScheduleId()))) continue;
            if (!coversProtected && (!canReadRosterTarget(access, employeeId, day, protectedByDate)
                    || (row != null && !day.equals(row.getEffectiveFrom())
                    && !canReadRosterTarget(access, employeeId, row.getEffectiveFrom(), protectedByDate)))) {
                continue;
            }
            visible.add(new RosterEntry(employeeId, person.get(code), person.get(first) + " " + person.get(last),
                    row == null ? null : row.getScheduleId(), row == null ? null : row.getEffectiveFrom(),
                    row == null ? null : row.getEffectiveTo()));
        }
        int from = (int) Math.min((long) page * size, visible.size());
        int to = Math.min(from + size, visible.size());
        return new RosterPage(visible.subList(from, to), visible.size(), page, size, access.date(), day);
    }

    private boolean canReadRosterTarget(AuthorizationService.Access access, Long employeeId, LocalDate day,
                                        Map<LocalDate, Set<Long>> protectedByDate) {
        // The caller already has organization-wide assignment authority. Only protected targets
        // need the per-employee location check for the supplementary protected permission.
        var current = protectedByDate.computeIfAbsent(access.date(),
                date -> Set.copyOf(authorization.protectedEmployees(date)));
        var effective = protectedByDate.computeIfAbsent(day,
                date -> Set.copyOf(authorization.protectedEmployees(date)));
        return (!current.contains(employeeId) && !effective.contains(employeeId))
                || authorization.canEmployee(access, MANAGE_ASSIGNMENT, MANAGE_PROTECTED, employeeId, day);
    }

    public List<AssignmentResponse> list(Long employeeId, LocalDate effectiveOn, String username) {
        var access = requireAccess(username);
        if (effectiveOn != null) requireDate(effectiveOn);
        Employee employee = employee(employeeId);
        requireTarget(access, employeeId, effectiveOn == null ? access.date() : effectiveOn);
        List<EmployeeScheduleAssignment> rows = effectiveOn == null
                ? assignments.findByEmployeeIdOrderByEffectiveFromAscIdAsc(employee.getId())
                : assignments.findEffectiveAt(employee.getId(), effectiveOn).map(List::of).orElseGet(List::of);
        rows.forEach(row -> requireTarget(access, employeeId, row.getEffectiveFrom()));
        if (rows.isEmpty()) return List.of();
        var byAssignment = issues.findByScheduleAssignmentIdInAndCodeOrderByIdAsc(rows.stream().map(EmployeeScheduleAssignment::getId).toList(),
                        AttendanceIssue.Code.ATTENDANCE_CYCLE_CONFIGURATION_ISSUE).stream()
                .collect(Collectors.groupingBy(AttendanceIssue::getScheduleAssignmentId));
        return rows.stream().map(row -> response(row, byAssignment.getOrDefault(row.getId(), List.of()))).toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AssignmentResponse create(Long employeeId, @NotNull @Valid AssignmentCreateRequest request, String username) {
        requireDate(request.effectiveFrom());
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var access = requireAccess(username);
        accounts.lockById(access.accountId()).orElseThrow(AuthorizationService::denied);
        employeeLock.lock(employeeId);
        Employee employee = employee(employeeId);
        em.refresh(employee); // An actor/target may already be managed before the row lock was acquired.
        scheduleLock.lockAll(List.of(request.scheduleId()));
        requireScheduleAvailable(request.scheduleId(), request.effectiveFrom());
        var business = businessTime.lockBusinessDate(clock);
        requireTarget(access, employeeId, request.effectiveFrom());
        if (!request.effectiveFrom().isAfter(business.date()))
            throw new BusinessRuleException("Phần khởi tạo assignment chỉ nhận ngày hiệu lực trong tương lai.");
        requireEmployeeFacts(employee, request.effectiveFrom(), business.date());
        if (assignments.existsByEmployeeId(employeeId))
            throw new ConflictException("Employee đã có timeline lịch; cần luồng thay lịch/cutover phù hợp.");
        var sourceSettings = businessTime.lockSettingsAt(request.effectiveFrom(), clock);
        Instant evidenceFrom = request.effectiveFrom().atStartOfDay(ZoneId.of(sourceSettings.timezone())).toInstant();
        if (sources.hasUsedOrLockedSource(employeeId, request.scheduleId(), request.effectiveFrom(), evidenceFrom))
            throw new ConflictException("Nguồn hoặc phạm vi đã chốt bị ảnh hưởng; cần correction phù hợp.");
        var coverage = sources.coverageAt(request.scheduleId(), request.effectiveFrom());
        var lwd = sources.approvedLastWorkingDates(employeeId);
        var beforeSource = businessTime.lockSettingsAt(request.effectiveFrom(), clock);
        var beforeWrite = businessTime.lockBusinessDate(clock);
        access = requireAccess(username);
        requireTarget(access, employeeId, request.effectiveFrom());
        if (!sourceSettings.equals(beforeSource) || !business.settingsId().equals(beforeWrite.settingsId())
                || !business.date().equals(beforeWrite.date()))
            throw new ConflictException("Settings hoặc ngày nghiệp vụ đã thay đổi. Vui lòng thực hiện lại.");

        EmployeeScheduleAssignment assignment = new EmployeeScheduleAssignment();
        assignment.setEmployeeId(employeeId);
        assignment.setScheduleId(request.scheduleId());
        assignment.setEffectiveFrom(request.effectiveFrom());
        assignment.setEffectiveTo(null);
        assignment.setReason(TextNormalizer.required(request.reason()));
        assignment.setCreatedById(access.accountId());
        assignments.save(assignment);
        List<AttendanceIssue> createdIssues = new ArrayList<>();
        if (coverage.isEmpty()) {
            AttendanceIssue issue = new AttendanceIssue();
            issue.setEmployeeId(employeeId);
            issue.setScheduleAssignmentId(assignment.getId());
            issue.setCode(AttendanceIssue.Code.ATTENDANCE_CYCLE_CONFIGURATION_ISSUE);
            issue.setBlocking(true);
            issue.setState(AttendanceIssue.State.OPEN);
            issue.setDetails("Thiếu Cycle inclusion cho Schedule " + request.scheduleId() + " tại effectiveFrom=" + request.effectiveFrom()
                    + ". Chỉ kiểm tại ngày bắt đầu; coverage các work_date phải được kiểm lại khi sinh ca/lập Period. Cần repair cấu hình trước finalize.");
            issue.setCreatedById(access.accountId());
            issues.save(issue);
            createdIssues.add(issue);
        }
        UserAccount actor = em.getReference(UserAccount.class, access.accountId());
        AuditLog audit = new AuditLog();
        audit.setActor(actor);
        audit.setActorUsername(actor.getUsername());
        audit.setAction("EMPLOYEE_SCHEDULE_ASSIGNED");
        audit.setEntityType("EmployeeScheduleAssignment");
        audit.setEntityId(assignment.getId());
        audit.setReason(assignment.getReason());
        Map<String, String> values = new LinkedHashMap<>();
        values.put("employeeId", employeeId.toString());
        values.put("scheduleId", request.scheduleId().toString());
        values.put("effectiveFrom", request.effectiveFrom().toString());
        values.put("coverageCheckedOn", request.effectiveFrom().toString());
        values.put("cycleId", coverage.map(c -> c.getCycleId().toString()).orElse("NONE"));
        values.put("inclusionId", coverage.map(c -> c.getInclusionId().toString()).orElse("NONE"));
        values.put("configurationIssueId", createdIssues.isEmpty() ? "NONE" : createdIssues.getFirst().getId().toString());
        values.put("approvedLwdSourceId", lwd.isEmpty() ? "NONE" : lwd.getFirst().getRequestId().toString());
        values.put("approvedLwd", lwd.isEmpty() ? "NONE" : lwd.getFirst().getLastWorkingDate().toString());
        values.put("clockSettingsId", business.settingsId().toString());
        values.put("clockTimezone", business.timezone());
        values.put("businessDate", business.date().toString());
        values.put("sourceSettingsId", sourceSettings.settingsId().toString());
        values.put("sourceTimezone", sourceSettings.timezone());
        values.put("checkedAt", beforeWrite.checkedAt().toString());
        audit.setAfterData(new AuditData(1, values));
        audit.setOccurredAt(LocalDateTime.ofInstant(beforeWrite.checkedAt(), ZoneOffset.UTC));
        em.persist(audit);
        em.flush();
        return response(assignment, createdIssues);
    }

    private void requireEmployeeFacts(Employee employee, LocalDate from, LocalDate today) {
        if (employee.getActualJoinDate() == null || employee.getActualJoinDate().isAfter(today)
                || employee.getOnboardingClosedAt() != null
                || (employee.getStatus() != EmployeeStatus.ACTIVE && employee.getStatus() != EmployeeStatus.TEMPORARILY_INACTIVE))
            throw new ConflictException("Phần khởi tạo cần Employee đã xác nhận nhận việc và chưa kết thúc quan hệ lao động.");
        if (sources.hasUnpublishedPlan(employee.getId(), from))
            throw new ConflictException("Kế hoạch Lifecycle/Personnel Change chưa có nguồn hiệu lực đầy đủ; cần đối chiếu trước gán lịch.");
        var lwd = sources.approvedLastWorkingDates(employee.getId());
        if (lwd.size() > 1 || lwd.stream().anyMatch(source -> source.getLastWorkingDate() == null))
            throw new ConflictException("Nguồn Last Working Date chưa nhất quán.");
        if (!lwd.isEmpty() && from.isAfter(lwd.getFirst().getLastWorkingDate()))
            throw new BusinessRuleException("Ngày gán lịch không được sau Last Working Date đã phê duyệt.");
    }

    private void requireScheduleAvailable(Long id, LocalDate from) {
        WorkSchedule schedule = em.find(WorkSchedule.class, id);
        em.refresh(schedule);
        if (schedule.getAvailableFrom() != null && from.isBefore(schedule.getAvailableFrom()))
            throw new BusinessRuleException("Revision lịch chưa có hiệu lực tại ngày gán.");
    }

    private Employee employee(Long id) {
        return employees.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nhân viên id=" + id));
    }

    private AuthorizationService.Access requireAccess(String username) {
        var access = authorization.access(username);
        authorization.requireOrganization(access, MANAGE_ASSIGNMENT);
        return access;
    }

    private void requireTarget(AuthorizationService.Access access, Long employee, LocalDate date) {
        if (!authorization.canEmployee(access, MANAGE_ASSIGNMENT, MANAGE_PROTECTED, employee, date)) throw AuthorizationService.denied();
    }

    private void requireDate(LocalDate date) {
        if (date.getYear() < 1 || date.getYear() > 9999)
            throw new BusinessRuleException("Ngày assignment phải hữu hạn và thuộc định dạng YYYY-MM-DD.");
    }

    private AssignmentResponse response(EmployeeScheduleAssignment row, List<AttendanceIssue> configurationIssues) {
        return new AssignmentResponse(row.getId(), row.getEmployeeId(), row.getScheduleId(), row.getEffectiveFrom(), row.getEffectiveTo(),
                row.getReason(), row.getCreatedById(), row.getCreatedAt(), configurationIssues.stream().map(i -> new ConfigurationIssueResponse(
                i.getId(), i.getPeriodId(), i.getState().name(), i.getBlocking(), i.getDetails(), i.getCreatedById(), i.getCreatedAt(),
                i.getResolution() == null ? null : i.getResolution().name(), i.getResolvedById(), i.getResolvedAt())).toList());
    }
}
