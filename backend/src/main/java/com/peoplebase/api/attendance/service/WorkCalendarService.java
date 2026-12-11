package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.WorkCalendarDtos.*;
import com.peoplebase.api.attendance.entity.WorkCalendarDay;
import com.peoplebase.api.attendance.enums.CalendarDayType;
import com.peoplebase.api.attendance.repository.WorkCalendarRepository;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import com.peoplebase.api.common.util.TextNormalizer;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.*;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WorkCalendarService {
    public static final String MANAGE_CALENDAR = "attendance.manage_calendar";
    private final WorkCalendarRepository calendar;
    private final WorkCalendarDateLock dateLock;
    private final UserAccountRepository accounts;
    private final AuthorizationService authorization;
    private final EmployeeIdentityService businessTime;
    private final Clock clock;
    private final EntityManager em;

    public List<CalendarDayResponse> list(@NotNull LocalDate from, @NotNull LocalDate to,
                                           CalendarDayType type, String username) {
        requireAccess(username);
        requireDate(from);
        requireDate(to);
        if (to.isBefore(from)) throw new BusinessRuleException("Ngày kết thúc phải từ ngày bắt đầu trở đi.");
        return calendar.findDays(from, to, type).stream().map(this::response).toList();
    }

    public CalendarDayResponse get(Long id, String username) {
        requireAccess(username);
        return response(calendar.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy ngày nghỉ id=" + id)));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CalendarDayResponse create(@NotNull @Valid CreateCalendarDayRequest request, String username) {
        requireDate(request.date());
        // Same authority lock order as Auth/catalog policy writers, then date -> Settings -> sources -> audit.
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var access = requireAccess(username);
        accounts.lockById(access.accountId()).orElseThrow(AuthorizationService::denied);
        dateLock.lock(request.date());
        var context = businessTime.lockBusinessDate(clock);
        if (!request.date().isAfter(context.date()))
            throw new BusinessRuleException("Phần khởi tạo Calendar chỉ nhận ngày nghỉ trong tương lai; ngày hiện tại/quá khứ cần luồng correction phù hợp.");
        if (calendar.existsByCalendarDate(request.date())) throw new ConflictException("Ngày này đã có cấu hình Calendar.");
        ZoneId zone = ZoneId.of(context.timezone());
        Instant eventFrom = request.date().atStartOfDay(zone).toInstant();
        Instant eventTo = request.date().plusDays(1).atStartOfDay(zone).toInstant();
        if (calendar.hasUsage(request.date(), eventFrom, eventTo))
            throw new ConflictException("Ngày này đã được nguồn nghiệp vụ sử dụng hoặc nằm trong phạm vi đã chốt; cần xử lý correction phù hợp.");
        access = requireAccess(username);
        var beforeWrite = businessTime.lockBusinessDate(clock);
        if (!beforeWrite.settingsId().equals(context.settingsId()) || !beforeWrite.date().equals(context.date()))
            throw new ConflictException("Cấu hình hoặc ngày nghiệp vụ đã thay đổi trong lúc xử lý. Vui lòng thực hiện lại.");
        Instant recordedAt = beforeWrite.checkedAt();

        WorkCalendarDay day = new WorkCalendarDay();
        day.setCalendarDate(request.date());
        day.setDayType(request.dayType());
        day.setName(TextNormalizer.required(request.name()));
        day.setCreatedById(access.accountId());
        calendar.save(day);

        UserAccount actor = em.getReference(UserAccount.class, access.accountId());
        AuditLog audit = new AuditLog();
        audit.setActor(actor);
        audit.setActorUsername(actor.getUsername());
        audit.setAction("WORK_CALENDAR_DAY_CREATED");
        audit.setEntityType("WorkCalendarDay");
        audit.setEntityId(day.getId());
        audit.setReason(TextNormalizer.required(request.reason()));
        audit.setAfterData(new AuditData(1, Map.of("date", day.getCalendarDate().toString(),
                "dayType", day.getDayType().name(), "name", day.getName(),
                "settingsId", context.settingsId().toString(), "businessTimezone", context.timezone(),
                "businessDate", context.date().toString(), "checkedAt", recordedAt.toString())));
        audit.setOccurredAt(LocalDateTime.ofInstant(recordedAt, ZoneOffset.UTC));
        em.persist(audit);
        em.flush();
        return response(day);
    }

    private AuthorizationService.Access requireAccess(String username) {
        var access = authorization.access(username);
        authorization.requireOrganization(access, MANAGE_CALENDAR);
        return access;
    }

    private void requireDate(LocalDate date) {
        // The API uses four-digit ISO dates; reject infinity/expanded years before JDBC conversion.
        if (date.getYear() < 1 || date.getYear() > 9999)
            throw new BusinessRuleException("Ngày Calendar phải hữu hạn và thuộc định dạng YYYY-MM-DD.");
    }

    private CalendarDayResponse response(WorkCalendarDay day) {
        return new CalendarDayResponse(day.getId(), day.getCalendarDate(), day.getDayType(), day.getName(), day.getCreatedById(), day.getCreatedAt());
    }
}
