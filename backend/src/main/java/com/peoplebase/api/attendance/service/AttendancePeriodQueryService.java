package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendancePeriodDtos.*;
import com.peoplebase.api.attendance.entity.AttendancePeriod;
import com.peoplebase.api.attendance.repository.*;
import com.peoplebase.api.attendance.service.AttendancePeriodFoundation.*;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import java.time.LocalDate;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, propagation = Propagation.REQUIRES_NEW)
public class AttendancePeriodQueryService {
    private final AttendancePeriodRepository periods;
    private final AttendancePeriodCoverageRepository coverage;
    private final AttendancePeriodFoundation foundation;
    private final AuthorizationService auth;

    public List<PeriodSummary> list(long cycleId, LocalDate from, LocalDate to, String username) {
        if (cycleId <= 0 || to.isBefore(from) || to.toEpochDay() - from.toEpochDay() >= 366)
            throw new BusinessRuleException("Cần Cycle hợp lệ và khoảng từ 1 đến 366 ngày.");
        long actor = viewer(username);
        var visible = new ArrayList<PeriodSummary>();
        for (var p : periods.findByCycleIdAndStartDateLessThanEqualAndEndDateGreaterThanEqualOrderByStartDateDesc(
                cycleId, to, from)) {
            summary(p, username, actor).ifPresent(visible::add);
        }
        return List.copyOf(visible);
    }

    public PeriodSummary detail(long id, String username) {
        if (id <= 0) throw new BusinessRuleException("ID kỳ công phải lớn hơn 0.");
        long actor = viewer(username);
        return summary(periods.findById(id).orElseThrow(
                () -> new ResourceNotFoundException("Không tìm thấy kỳ công.")), username, actor)
                .orElseThrow(AuthorizationService::denied);
    }

    public PeriodHistory history(long id, String username) {
        var header = detail(id, username);
        var versions = periods.findVersions(id).stream().map(v -> new PeriodRevision(
                v.getId(), v.getVersionNo(), v.getSealed(), v.getReviewedById(), v.getReviewedAt(),
                v.getFinalizedById(), v.getFinalizedAt())).toList();
        var reopens = periods.findReopens(id).stream().map(r -> new ReopenEvent(r.getVersionNo(),
                r.getReopenedById(), r.getReopenedAt(), r.getReason())).toList();
        return new PeriodHistory(header, versions, reopens, coverage.events(id));
    }

    private long viewer(String username) {
        var actor = auth.access(username);
        if (!actor.has(Action.VIEW.permission)) throw AuthorizationService.denied();
        return actor.accountId();
    }

    private Optional<PeriodSummary> summary(AttendancePeriod p, String username, long actor) {
        var employees = new TreeSet<>(coverage.linkedEmployees(p.getId()));
        coverage.days(p.getCycleId(), p.getStartDate(), p.getEndDate()).forEach(d -> employees.add(d.employeeId()));
        coverage.overtimeBlockers(p.getId()).forEach(d -> employees.add(d.employeeId()));
        var dates = p.getStartDate().datesUntil(p.getEndDate().plusDays(1)).toList();
        if (!foundation.canView(username, actor,
                employees.stream().flatMap(e -> dates.stream().map(d -> new Target(e, d))).toList()))
            return Optional.empty();
        return Optional.of(new PeriodSummary(p.getId(), p.getCycleId(), p.getStartDate(), p.getEndDate(), p.getState(),
                p.getVersion(), p.getCurrentFinalizedVersionNo(), p.getCreatedById(), p.getCreatedAt()));
    }
}
