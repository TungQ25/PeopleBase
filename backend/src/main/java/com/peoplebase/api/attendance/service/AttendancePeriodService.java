package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendancePeriodDtos.*;
import com.peoplebase.api.attendance.entity.AttendanceCycle;
import com.peoplebase.api.attendance.entity.AttendancePeriod;
import com.peoplebase.api.attendance.entity.AttendancePeriodVersion;
import com.peoplebase.api.attendance.repository.*;
import com.peoplebase.api.attendance.repository.AttendancePeriodCoverageRepository.Day;
import com.peoplebase.api.attendance.service.AttendancePeriodFoundation.*;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.UserAccount;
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

@Service
@Validated
@RequiredArgsConstructor
public class AttendancePeriodService {
    private final AttendancePeriodFoundation foundation;
    private final AttendanceCycleRepository cycles;
    private final AttendancePeriodRepository periods;
    private final AttendancePeriodCoverageRepository coverage;
    private final CycleRepairSourceRepository sources;
    private final ScheduleAssignmentEmployeeLock employeeLock;
    private final ScheduleSourceCorrectionService corrections;
    private final AttendanceCycleScheduleLock scheduleLock;
    private final EmployeeIdentityService businessTime;
    private final Clock clock;
    private final EntityManager em;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Created create(@Valid @NotNull CreateRequest request, String username) {
        long actor = foundation.lockActor(username, Action.MANAGE);
        long id = request.cycleId();
        var cycle = cycles.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chu kỳ công."));
        var start = request.startDate();
        var end = endDate(cycle, start);
        var scope = lockCoverage(id, start, end, null, username, actor);
        if (!end.equals(endDate(scope.cycle(), start)))
            throw new ConflictException("Cấu hình chu kỳ đã thay đổi.");
        for (var day : scope.days()) {
            if (day.inclusionId() == null)
                throw new ConflictException("Thiếu cấu hình chu kỳ cho lịch " + day.scheduleId() + " ngày " + day.date());
        }
        if (sources.hasPeriod(id, start, end.plusDays(1)))
            throw new ConflictException("Khoảng ngày đã có kỳ công của chu kỳ này.");

        var period = new AttendancePeriod();
        period.setCycleId(id);
        period.setStartDate(start);
        period.setEndDate(end);
        period.setState(AttendancePeriod.State.OPEN);
        period.setCreatedById(actor);
        em.persist(period);
        audit(period, scope, "ATTENDANCE_PERIOD_CREATED", request.reason(), Map.of());
        return new Created(period.getId(), id, start, end, period.getState(), period.getVersion(),
                scope.employeeCount(), scope.days().size());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Reviewed review(long id, @Valid @NotNull StartReview request, String username) {
        if (id <= 0) throw new BusinessRuleException("ID kỳ công phải lớn hơn 0.");
        long actor = foundation.lockActor(username, Action.MANAGE);
        var initial = periods.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy kỳ công."));
        var scope = lockCoverage(initial.getCycleId(), initial.getStartDate(), initial.getEndDate(),
                id, username, actor);
        var row = scope.header();
        AttendancePeriodFoundation.requireVersion(row, request.expectedVersion());
        var previous = row.getState();
        if (previous != AttendancePeriod.State.OPEN && previous != AttendancePeriod.State.REOPENED)
            throw new ConflictException("Chỉ có thể bắt đầu rà soát kỳ OPEN hoặc REOPENED.");
        var last = row.getCurrentFinalizedVersionNo();
        var at = scope.business().checkedAt().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        if (last != null && periods.findReopens(id).stream().noneMatch(r ->
                last.equals(r.getVersionNo()) && !r.getReopenedAt().isAfter(at)))
            throw new ConflictException("Thiếu bằng chứng mở lại phiên bản đã chốt.");
        int next = last == null ? 1 : Math.incrementExact(last);
        if (periods.findVersion(id, next).isPresent())
            throw new ConflictException("Phiên bản rà soát đã tồn tại.");
        var period = periods.findById(id).orElseThrow();
        period.setState(AttendancePeriod.State.REVIEWING);
        var draft = new AttendancePeriodVersion();
        draft.setPeriodId(id);
        draft.setVersionNo(next);
        draft.setCreatedById(actor);
        draft.setReviewedById(actor);
        draft.setReviewedAt(at);
        em.persist(draft);
        em.flush();
        audit(period, scope, "ATTENDANCE_PERIOD_REVIEW_STARTED", request.reason(), Map.of(
                "previousState", previous.name(), "previousVersion", Long.toString(row.getVersion()),
                "version", period.getVersion().toString(), "reviewVersionNo", Integer.toString(next),
                "periodVersionId", draft.getId().toString(), "reviewedAt", at.toString()));
        return new Reviewed(id, period.getState(), period.getVersion(), next, last, actor, at);
    }

    private record Scope(AttendanceCycle cycle, List<Day> days, int employeeCount,
                         Authority auth, BusinessDateContext business, AttendancePeriodRepository.LockedPeriod header) {}

    private Scope lockCoverage(long id, LocalDate start, LocalDate end, Long periodId, String username, long actor) {
        var days = coverage.days(id, start, end);
        List<Long> linked = periodId == null ? List.of() : coverage.linkedEmployees(periodId);
        var employees = java.util.stream.Stream.concat(days.stream().map(Day::employeeId), linked.stream())
                .distinct().sorted().toList();
        if (employees.isEmpty()) throw new ConflictException("Không có nhân viên thuộc kỳ công.");
        employeeLock.lockAll(employees);
        corrections.lockEmployeeSources(employees);
        scheduleLock.lockAll(days.stream().map(Day::scheduleId).toList());
        coverage.lockCycle(id);
        var header = periodId == null ? null : periods.lockHeader(periodId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy kỳ công."));
        em.clear();
        var current = cycles.findById(id).orElseThrow();
        var business = businessTime.lockBusinessDate(clock);
        if (!days.equals(coverage.days(id, start, end))
                || (periodId != null && !linked.equals(coverage.linkedEmployees(periodId))))
            throw new ConflictException("Phạm vi kỳ công đã thay đổi. Vui lòng thực hiện lại.");
        var targets = new LinkedHashSet<Target>();
        days.forEach(d -> targets.add(new Target(d.employeeId(), d.date())));
        for (long employee : linked)
            start.datesUntil(end.plusDays(1)).forEach(date -> targets.add(new Target(employee, date)));
        var auth = foundation.authorize(username, actor, Action.MANAGE, targets);
        return new Scope(current, days, employees.size(), auth, business, header);
    }

    private void audit(AttendancePeriod period, Scope scope, String action, String reason, Map<String,String> details) {
        var business = scope.business();
        var auth = scope.auth();
        var days = scope.days();
        var account = em.getReference(UserAccount.class, auth.actorId());
        var audit = new AuditLog();
        audit.setActor(account);
        audit.setActorUsername(account.getUsername());
        audit.setAction(action);
        audit.setEntityType("AttendancePeriod");
        audit.setEntityId(period.getId());
        audit.setReason(TextNormalizer.required(reason));
        var values = new LinkedHashMap<>(details);
        values.put("cycleId", period.getCycleId().toString());
        values.put("cycleRevision", scope.cycle().getRevisionNo().toString());
        values.put("startDate", period.getStartDate().toString());
        values.put("endDate", period.getEndDate().toString());
        values.put("state", period.getState().name());
        values.put("employeeCount", Integer.toString(scope.employeeCount()));
        values.put("employeeDayCount", Integer.toString(days.size()));
        values.put("inclusionIds", days.stream().map(Day::inclusionId).filter(Objects::nonNull)
                .distinct().sorted().toList().toString());
        values.put("grant", auth.grant().toString());
        if (auth.protectedGrant() != null) values.put("protectedGrant", auth.protectedGrant().toString());
        values.put("clockSettingsId", business.settingsId().toString());
        audit.setAfterData(new AuditData(1, values));
        audit.setOccurredAt(LocalDateTime.ofInstant(business.checkedAt(), ZoneOffset.UTC));
        em.persist(audit);
        em.flush();
    }

    static LocalDate endDate(AttendanceCycle cycle, LocalDate start) {
        if (start.getYear() < 1 || start.getYear() > 9999 || start.getDayOfMonth() != cycle.getStartDay())
            throw new BusinessRuleException("Ngày bắt đầu không khớp cấu hình chu kỳ.");
        var month = YearMonth.from(start).plusMonths(cycle.getEndMonthOffset());
        int day = cycle.getEndDay() == null ? month.lengthOfMonth() : cycle.getEndDay();
        if (month.getYear() > 9999 || !month.isValidDay(day))
            throw new BusinessRuleException("Ngày kết thúc theo cấu hình không tồn tại trong tháng.");
        var end = month.atDay(day);
        if (start.isBefore(cycle.getEffectiveFrom())
                || (cycle.getEffectiveTo() != null && !end.isBefore(cycle.getEffectiveTo())))
            throw new BusinessRuleException("Toàn bộ kỳ công phải nằm trong hiệu lực chu kỳ.");
        return end;
    }
}
