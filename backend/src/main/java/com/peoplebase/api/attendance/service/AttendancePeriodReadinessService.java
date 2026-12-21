package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendancePeriodDtos.*;
import com.peoplebase.api.attendance.entity.AttendancePeriod;
import com.peoplebase.api.attendance.repository.*;
import com.peoplebase.api.attendance.service.AttendancePeriodFoundation.*;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
public class AttendancePeriodReadinessService {
    private final AttendancePeriodRepository periods;
    private final AttendancePeriodCoverageRepository coverage;
    private final AttendanceExceptionReadRepository exceptions;
    private final AttendanceReadRepository settings;
    private final AttendanceReadinessChecks checks;
    private final AttendancePeriodFoundation foundation;
    private final AuthorizationService authorization;
    private final Clock clock;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, propagation = Propagation.REQUIRES_NEW)
    public Readiness read(long id, String username) {
        if (id <= 0) throw new BusinessRuleException("ID kỳ công phải lớn hơn 0.");
        var actor = authorization.access(username);
        if (!actor.has(Action.VIEW.permission)) throw AuthorizationService.denied();
        var period = periods.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy kỳ công."));
        return evaluate(period, clock.instant(), username, actor.accountId(), Action.VIEW);
    }

    // Join the caller's transaction. Never reuse an earlier GET snapshot to authorize publication.
    @Transactional(propagation = Propagation.MANDATORY)
    public Readiness forPublication(AttendancePeriod period, Instant now, String username, long actorId) {
        return evaluate(period, now, username, actorId, Action.FINALIZE);
    }

    private Readiness evaluate(AttendancePeriod period, Instant now, String username, long actorId, Action action) {
        long id = period.getId();
        var start = period.getStartDate();
        var end = period.getEndDate();
        var cycle = period.getCycleId();
        var days = coverage.days(cycle, start, end);
        var ot = coverage.overtimeBlockers(id);
        var employees = new TreeSet<>(coverage.linkedEmployees(id));
        days.forEach(d -> employees.add(d.employeeId()));
        ot.forEach(d -> employees.add(d.employeeId()));
        if (employees.isEmpty()) throw new ConflictException("Không có nhân viên thuộc kỳ công.");
        // As for employee readiness, issues and source history can span the entire period.
        var dates = start.datesUntil(end.plusDays(1)).toList();
        var targets = employees.stream().flatMap(e -> dates.stream().map(d -> new Target(e, d))).toList();
        foundation.authorize(username, actorId, action, targets);

        var zones = new HashMap<LocalDate,String>();
        for (var date : dates) {
            var rows = settings.settings(date, now);
            if (rows.size() != 1) throw new ConflictException("Cần đúng một Settings đã duyệt cho ngày " + date);
            zones.put(date, (String) rows.getFirst().get("business_timezone"));
        }
        var reasons = new LinkedHashSet<String>();
        if (period.getState() != AttendancePeriod.State.REVIEWING) reasons.add("NOT_REVIEWING");
        else if (!hasReview(period, now)) reasons.add("MISSING_REVIEW");
        if (period.getState() == AttendancePeriod.State.REVIEWING && period.getCurrentFinalizedVersionNo() != null) {
            var previous = periods.findVersion(id, period.getCurrentFinalizedVersionNo())
                    .orElseThrow(() -> new ConflictException("Không tìm thấy phiên bản đã chốt."));
            if (coverage.reopenBlocked(id, previous.getId())) reasons.add("DOWNSTREAM_LOCKED");
        }
        try {
            if (!end.isBefore(now.atZone(ZoneId.of(zones.get(end))).toLocalDate())) reasons.add("PERIOD_NOT_ENDED");
        } catch (DateTimeException invalid) {
            throw new ConflictException("Business Timezone của nguồn không khả dụng.");
        }
        if (days.stream().noneMatch(d -> d.inclusionId() != null)) reasons.add("NO_COVERAGE");
        if (!ot.isEmpty()) reasons.add("OVERTIME_BLOCKED");
        if (!coverage.blockingIssueIds(id).isEmpty()) reasons.add("OPEN_ISSUES");

        var blocked = new ArrayList<EmployeeBlockers>();
        for (long employee : employees) {
            var rows = exceptions.days(Map.of("employee", employee, "from", start, "to", end.plusDays(1),
                    "period", id, "cycle", cycle, "now", Timestamp.from(now)));
            if (rows.isEmpty()) reasons.add("UNRESOLVED_MEMBERSHIP");
            var failures = checks.blockers(employee, id, cycle, rows, zones::get);
            if (!failures.isEmpty()) blocked.add(new EmployeeBlockers(employee, failures));
        }
        return new Readiness(id, period.getState(), period.getVersion(), start, end, now,
                reasons.isEmpty() && blocked.isEmpty(), employees.size(), List.copyOf(reasons), List.copyOf(blocked),
                action==Action.VIEW ? coverage.blockingIssuesByCode(id,blocked.stream().flatMap(e -> e.days().stream())
                        .flatMap(d -> d.issueIds().stream()).distinct().toList()) : Map.of());
    }

    private boolean hasReview(AttendancePeriod period, Instant now) {
        var last = period.getCurrentFinalizedVersionNo();
        int next = last == null ? 1 : Math.incrementExact(last);
        return periods.findVersion(period.getId(), next).filter(v -> !v.getSealed()
                && v.getReviewedById() != null && v.getReviewedAt() != null && !v.getReviewedAt().isAfter(now)
                && (last == null || periods.findReopens(period.getId()).stream().anyMatch(r ->
                    last.equals(r.getVersionNo()) && !r.getReopenedAt().isAfter(v.getReviewedAt())))).isPresent();
    }
}
