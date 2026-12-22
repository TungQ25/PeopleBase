package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.WorkCalendarDtos.*;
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
public class WorkCalendarAdjustmentService {
    public static final String MANAGE_PROTECTED = "attendance.manage_calendar_protected";
    private final WorkCalendarRepository calendar;
    private final WorkCalendarService reader;
    private final WorkCalendarDateLock dateLock;
    private final ScheduleAssignmentEmployeeLock employeeLock;
    private final UserAccountRepository accounts;
    private final AuthorizationService authorization;
    private final EmployeeIdentityService businessTime;
    private final Clock clock;
    private final EntityManager em;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CalendarDayResponse adjust(
            Long calendarId, @NotNull @Valid AdjustCalendarDayRequest request, String username) {
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var access = authorization.access(username);
        authorization.requireOrganization(access, WorkCalendarService.MANAGE_CALENDAR);
        accounts.lockById(access.accountId()).orElseThrow(AuthorizationService::denied);
        var source =
                calendar.findById(calendarId)
                        .orElseThrow(
                                () -> new ResourceNotFoundException("Không tìm thấy Calendar."));
        LocalDate date = source.getCalendarDate();
        var employees = impacts(date);
        authorize(username, employees, date);
        if (!employees.isEmpty()) {
            employeeLock.lockAll(employees);
            for (String table :
                    List.of(
                            "employee_assignments",
                            "manager_assignments",
                            "employee_status_periods"))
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
        dateLock.lock(date);
        if (!employees.equals(impacts(date)))
            throw new ConflictException(
                    "Tập nhân viên bị ảnh hưởng đã đổi. Vui lòng thực hiện lại.");
        var business = businessTime.lockBusinessDate(clock);
        if (!date.isAfter(business.date()))
            throw new BusinessRuleException(
                    "Điều chỉnh Calendar thông thường chỉ cho ngày tương lai; ngày hiện tại/quá khứ"
                        + " cần correction.");
        var settings = businessTime.lockSettingsAt(date, clock);
        ZoneId zone = ZoneId.of(settings.timezone());
        // Include the clock timezone as well as source timezone when classifying unpinned evidence.
        Instant start = date.atStartOfDay(zone).toInstant(),
                end = date.plusDays(1).atStartOfDay(zone).toInstant();
        Instant clockStart = date.atStartOfDay(ZoneId.of(business.timezone())).toInstant(),
                clockEnd =
                        date.plusDays(1).atStartOfDay(ZoneId.of(business.timezone())).toInstant();
        if (calendar.hasUsage(
                date,
                start.isBefore(clockStart) ? start : clockStart,
                end.isAfter(clockEnd) ? end : clockEnd))
            throw new ConflictException("Ngày đã dùng hoặc đã khóa; cần correction.");
        var old = calendar.states(date, date.plusDays(1)).getFirst();
        if (old.getRevisionNo() != request.expectedRevisionNo())
            throw new ConflictException("Calendar revision đã thay đổi. Vui lòng tải lại.");
        if (old.getActive() == request.active()
                && old.getDayType().equals(request.dayType().name())
                && old.getName().equals(TextNormalizer.required(request.name())))
            throw new ConflictException("Không có thay đổi Calendar.");
        authorize(username, employees, date);
        var checked = businessTime.lockBusinessDate(clock);
        if (!business.settingsId().equals(checked.settingsId())
                || !business.date().equals(checked.date()))
            throw new ConflictException("Ngày nghiệp vụ hoặc Settings đã thay đổi.");
        Long id =
                (Long)
                        em.createNativeQuery(
                                        """
insert into work_calendar_adjustments(calendar_day_id,revision_no,active,day_type,name,reason,created_by_id)
values (:calendar,:revision,:active,:type,:name,:reason,:actor) returning id
""",
                                        Long.class)
                                .setParameter("calendar", calendarId)
                                .setParameter("revision", old.getRevisionNo() + 1)
                                .setParameter("active", request.active())
                                .setParameter("type", request.dayType().name())
                                .setParameter("name", TextNormalizer.required(request.name()))
                                .setParameter("reason", TextNormalizer.required(request.reason()))
                                .setParameter("actor", access.accountId())
                                .getSingleResult();
        UserAccount actor = em.getReference(UserAccount.class, access.accountId());
        AuditLog audit = new AuditLog();
        audit.setActor(actor);
        audit.setActorUsername(actor.getUsername());
        audit.setAction("WORK_CALENDAR_ADJUSTED");
        audit.setEntityType("WorkCalendarDay");
        audit.setEntityId(calendarId);
        audit.setReason(TextNormalizer.required(request.reason()));
        audit.setBeforeData(
                new AuditData(
                        1,
                        Map.of(
                                "active",
                                Boolean.toString(old.getActive()),
                                "dayType",
                                old.getDayType(),
                                "name",
                                old.getName(),
                                "revisionNo",
                                Integer.toString(old.getRevisionNo()))));
        audit.setAfterData(
                new AuditData(
                        1,
                        Map.of(
                                "adjustmentId",
                                id.toString(),
                                "active",
                                request.active().toString(),
                                "dayType",
                                request.dayType().name(),
                                "name",
                                TextNormalizer.required(request.name()),
                                "revisionNo",
                                Integer.toString(old.getRevisionNo() + 1),
                                "date",
                                date.toString(),
                                "settingsId",
                                settings.settingsId().toString(),
                                "checkedAt",
                                checked.checkedAt().toString())));
        audit.setOccurredAt(LocalDateTime.ofInstant(checked.checkedAt(), ZoneOffset.UTC));
        em.persist(audit);
        em.flush();
        return reader.get(calendarId, username);
    }

    @SuppressWarnings("unchecked")
    private List<Long> impacts(LocalDate date) {
        return em.createNativeQuery(
                        "select distinct employee_id from employee_schedule_assignments where"
                            + " effective_period @> cast(:date as date) order by employee_id",
                        Long.class)
                .setParameter("date", date)
                .getResultList();
    }

    private void authorize(String username, List<Long> employees, LocalDate date) {
        var access = authorization.access(username);
        authorization.requireOrganization(access, WorkCalendarService.MANAGE_CALENDAR);
        for (Long employee : employees)
            if (!authorization.canEmployee(
                    access, WorkCalendarService.MANAGE_CALENDAR, MANAGE_PROTECTED, employee, date))
                throw AuthorizationService.denied();
    }
}
