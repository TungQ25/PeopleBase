package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendancePeriodDtos.*;
import com.peoplebase.api.attendance.entity.AttendanceCycle;
import com.peoplebase.api.attendance.entity.AttendancePeriod;
import com.peoplebase.api.attendance.repository.*;
import com.peoplebase.api.attendance.repository.AttendancePeriodCoverageRepository.Day;
import com.peoplebase.api.attendance.service.AttendancePeriodFoundation.*;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.UserAccount;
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
public class AttendancePeriodService {
    private final AttendancePeriodFoundation foundation;
    private final AttendanceCycleRepository cycles;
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
        var days = coverage.days(id, start, end);
        if (days.isEmpty()) throw new ConflictException("Không có nhân viên thuộc kỳ công.");
        var employees = days.stream().map(Day::employeeId).distinct().sorted().toList();
        employeeLock.lockAll(employees);
        corrections.lockEmployeeSources(employees);
        scheduleLock.lockAll(days.stream().map(Day::scheduleId).toList());
        coverage.lockCycle(id);
        em.clear();
        var current = cycles.findById(id).orElseThrow();
        var business = businessTime.lockBusinessDate(clock);
        if (!end.equals(endDate(current, start)) || !days.equals(coverage.days(id, start, end)))
            throw new ConflictException("Phạm vi kỳ công đã thay đổi. Vui lòng thực hiện lại.");
        var auth = foundation.authorize(username, actor, Action.MANAGE,
                days.stream().map(d -> new Target(d.employeeId(), d.date())).toList());
        for (var day : days) {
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
        var response = new Created(period.getId(), id, start, end, period.getState(), period.getVersion(),
                employees.size(), days.size());
        var account = em.getReference(UserAccount.class, actor);
        var audit = new AuditLog();
        audit.setActor(account);
        audit.setActorUsername(account.getUsername());
        audit.setAction("ATTENDANCE_PERIOD_CREATED");
        audit.setEntityType("AttendancePeriod");
        audit.setEntityId(period.getId());
        audit.setReason(TextNormalizer.required(request.reason()));
        var values = new LinkedHashMap<String,String>();
        values.put("cycleId", Long.toString(id));
        values.put("cycleRevision", current.getRevisionNo().toString());
        values.put("startDate", start.toString());
        values.put("endDate", end.toString());
        values.put("state", period.getState().name());
        values.put("employeeCount", Integer.toString(employees.size()));
        values.put("employeeDayCount", Integer.toString(days.size()));
        values.put("inclusionIds", days.stream().map(Day::inclusionId).distinct().sorted().toList().toString());
        values.put("grant", auth.grant().toString());
        if (auth.protectedGrant() != null) values.put("protectedGrant", auth.protectedGrant().toString());
        values.put("clockSettingsId", business.settingsId().toString());
        audit.setAfterData(new AuditData(1, values));
        audit.setOccurredAt(LocalDateTime.ofInstant(business.checkedAt(), ZoneOffset.UTC));
        em.persist(audit);
        em.flush();
        return response;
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
