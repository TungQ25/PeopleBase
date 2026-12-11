package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendanceCycleDtos.*;
import com.peoplebase.api.attendance.entity.AttendanceCycle;
import com.peoplebase.api.attendance.entity.AttendanceCycleSchedule;
import com.peoplebase.api.attendance.repository.AttendanceCycleRepository;
import com.peoplebase.api.attendance.repository.AttendanceCycleScheduleRepository;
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
public class AttendanceCycleService {
    public static final String MANAGE_CYCLE = "attendance.manage_cycle";
    private final AttendanceCycleRepository cycles;
    private final AttendanceCycleScheduleRepository inclusions;
    private final AttendanceCycleScheduleLock scheduleLock;
    private final UserAccountRepository accounts;
    private final AuthorizationService authorization;
    private final EmployeeIdentityService businessTime;
    private final Clock clock;
    private final EntityManager em;

    /** Filters select aggregates; responses retain all stored inclusion ranges, without clipping. */
    public List<CycleResponse> list(LocalDate effectiveOn, Long scheduleId, String username) {
        requireAccess(username);
        if (effectiveOn != null) requireDate(effectiveOn);
        if (scheduleId != null && scheduleId <= 0) throw new BusinessRuleException("Schedule ID phải lớn hơn 0.");
        var found = cycles.findAllByOrderByCodeAscRevisionNoAsc().stream()
                .filter(c -> effectiveOn == null || covers(c.getEffectiveFrom(), c.getEffectiveTo(), effectiveOn)).toList();
        if (found.isEmpty()) return List.of();
        var byCycle = inclusions.findByCycleIdInOrderByCycleIdAscEffectiveFromAscScheduleIdAscIdAsc(found.stream().map(AttendanceCycle::getId).toList())
                .stream().collect(Collectors.groupingBy(AttendanceCycleSchedule::getCycleId));
        return found.stream().filter(c -> scheduleId == null || byCycle.getOrDefault(c.getId(), List.of()).stream()
                        .anyMatch(i -> i.getScheduleId().equals(scheduleId)
                                && (effectiveOn == null || covers(i.getEffectiveFrom(), i.getEffectiveTo(), effectiveOn))))
                .map(c -> response(c, byCycle.getOrDefault(c.getId(), List.of()))).toList();
    }

    public CycleResponse get(Long id, String username) {
        requireAccess(username);
        AttendanceCycle cycle = cycles.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chu kỳ id=" + id));
        return response(cycle, inclusions.findByCycleIdInOrderByCycleIdAscEffectiveFromAscScheduleIdAscIdAsc(List.of(id)));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CycleResponse create(@NotNull @Valid CycleCreateRequest request, String username) {
        validate(request);
        String code = TextNormalizer.code(request.code());
        if (code.length() > 50) throw new BusinessRuleException("Mã Cycle sau chuẩn hóa không được quá 50 ký tự.");
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var access = requireAccess(username);
        accounts.lockById(access.accountId()).orElseThrow(AuthorizationService::denied);
        scheduleLock.lockAll(request.inclusions().stream().map(InclusionCreateRequest::scheduleId).toList());
        var business = businessTime.lockBusinessDate(clock);
        if (!request.effectiveFrom().isAfter(business.date()))
            throw new BusinessRuleException("Phần khởi tạo Cycle chỉ nhận cấu hình có hiệu lực trong tương lai.");
        var source = businessTime.lockSettingsAt(request.effectiveFrom(), clock);
        if (cycles.existsByCode(code)) throw new ConflictException("Mã Cycle đã tồn tại; phần này không thay thế revision.");
        for (var inclusion : request.inclusions()) {
            if (inclusions.overlaps(inclusion.scheduleId(), inclusion.effectiveFrom(), inclusion.effectiveTo()))
                throw new ConflictException("Lịch làm việc đã thuộc một Cycle trong khoảng hiệu lực này.");
            if (inclusions.hasUsage(inclusion.scheduleId(), inclusion.effectiveFrom(), inclusion.effectiveTo()))
                throw new ConflictException("Khoảng lịch đã được gán hoặc sử dụng; cần luồng cấu hình/correction phù hợp.");
        }
        var beforeSource = businessTime.lockSettingsAt(request.effectiveFrom(), clock);
        var beforeWrite = businessTime.lockBusinessDate(clock);
        access = requireAccess(username);
        if (!source.equals(beforeSource) || !business.settingsId().equals(beforeWrite.settingsId())
                || !business.date().equals(beforeWrite.date()))
            throw new ConflictException("Settings hoặc ngày nghiệp vụ đã thay đổi. Vui lòng thực hiện lại.");

        AttendanceCycle cycle = new AttendanceCycle();
        cycle.setCode(code);
        cycle.setRevisionNo(1);
        cycle.setStartDay(request.startDay());
        cycle.setEndDay(request.endDay());
        cycle.setEndMonthOffset(request.endMonthOffset());
        cycle.setEffectiveFrom(request.effectiveFrom());
        cycle.setEffectiveTo(request.effectiveTo());
        cycle.setOrganizationSettingsId(source.settingsId());
        cycle.setBusinessTimezone(source.timezone());
        cycle.setCreatedById(access.accountId());
        cycles.save(cycle);
        List<AttendanceCycleSchedule> rows = request.inclusions().stream()
                .sorted(Comparator.comparing(InclusionCreateRequest::effectiveFrom).thenComparing(InclusionCreateRequest::scheduleId))
                .map(input -> {
                    AttendanceCycleSchedule row = new AttendanceCycleSchedule();
                    row.setCycleId(cycle.getId());
                    row.setScheduleId(input.scheduleId());
                    row.setEffectiveFrom(input.effectiveFrom());
                    row.setEffectiveTo(input.effectiveTo());
                    return row;
                }).toList();
        inclusions.saveAll(rows);
        UserAccount actor = em.getReference(UserAccount.class, access.accountId());
        AuditLog audit = new AuditLog();
        audit.setActor(actor);
        audit.setActorUsername(actor.getUsername());
        audit.setAction("ATTENDANCE_CYCLE_CREATED");
        audit.setEntityType("AttendanceCycle");
        audit.setEntityId(cycle.getId());
        audit.setReason(TextNormalizer.required(request.reason()));
        Map<String, String> values = new LinkedHashMap<>();
        values.put("code", code);
        values.put("revisionNo", "1");
        values.put("startDay", request.startDay().toString());
        values.put("endDay", request.endDay() == null ? "END_OF_MONTH" : request.endDay().toString());
        values.put("endMonthOffset", request.endMonthOffset().toString());
        values.put("effectiveFrom", request.effectiveFrom().toString());
        values.put("effectiveTo", String.valueOf(request.effectiveTo()));
        values.put("settingsId", source.settingsId().toString());
        values.put("businessTimezone", source.timezone());
        values.put("clockSettingsId", business.settingsId().toString());
        values.put("clockTimezone", business.timezone());
        values.put("businessDate", business.date().toString());
        values.put("checkedAt", beforeWrite.checkedAt().toString());
        values.put("inclusions", rows.stream().map(i -> i.getId() + ":" + i.getScheduleId() + ":"
                + i.getEffectiveFrom() + "/" + i.getEffectiveTo()).collect(Collectors.joining(",")));
        audit.setAfterData(new AuditData(1, values));
        audit.setOccurredAt(LocalDateTime.ofInstant(beforeWrite.checkedAt(), ZoneOffset.UTC));
        em.persist(audit);
        em.flush();
        return response(cycle, rows);
    }

    private void validate(CycleCreateRequest request) {
        requireRange(request.effectiveFrom(), request.effectiveTo());
        if (request.endMonthOffset() == 0 && request.endDay() != null && request.endDay() < request.startDay())
            throw new BusinessRuleException("Ngày kết thúc cùng tháng không được trước ngày bắt đầu.");
        Map<Long, List<InclusionCreateRequest>> bySchedule = new HashMap<>();
        for (var i : request.inclusions()) {
            requireRange(i.effectiveFrom(), i.effectiveTo());
            if (i.effectiveFrom().isBefore(request.effectiveFrom()) || (request.effectiveTo() != null
                    && (i.effectiveTo() == null || i.effectiveTo().isAfter(request.effectiveTo()))))
                throw new BusinessRuleException("Khoảng inclusion phải nằm trong hiệu lực Cycle.");
            bySchedule.computeIfAbsent(i.scheduleId(), key -> new ArrayList<>()).add(i);
        }
        for (var group : bySchedule.values()) {
            group.sort(Comparator.comparing(InclusionCreateRequest::effectiveFrom));
            for (int index = 1; index < group.size(); index++) {
                var previous = group.get(index - 1);
                if (previous.effectiveTo() == null || group.get(index).effectiveFrom().isBefore(previous.effectiveTo()))
                    throw new BusinessRuleException("Các inclusion của cùng lịch không được chồng khoảng hiệu lực.");
            }
        }
    }

    private void requireRange(LocalDate from, LocalDate to) {
        requireDate(from);
        if (to != null) {
            requireDate(to);
            if (!to.isAfter(from)) throw new BusinessRuleException("Ngày kết thúc phải sau ngày bắt đầu.");
        }
    }

    private void requireDate(LocalDate date) {
        if (date.getYear() < 1 || date.getYear() > 9999)
            throw new BusinessRuleException("Ngày Cycle phải hữu hạn và thuộc định dạng YYYY-MM-DD.");
    }

    private boolean covers(LocalDate from, LocalDate to, LocalDate date) {
        return !date.isBefore(from) && (to == null || date.isBefore(to));
    }

    private AuthorizationService.Access requireAccess(String username) {
        var access = authorization.access(username);
        authorization.requireOrganization(access, MANAGE_CYCLE);
        return access;
    }

    private CycleResponse response(AttendanceCycle c, List<AttendanceCycleSchedule> rows) {
        return new CycleResponse(c.getId(), c.getCode(), c.getRevisionNo(), c.getStartDay(), c.getEndDay(),
                c.getEndMonthOffset(), c.getEffectiveFrom(), c.getEffectiveTo(), c.getOrganizationSettingsId(),
                c.getBusinessTimezone(), c.getCreatedById(), c.getCreatedAt(), rows.stream().map(i ->
                new InclusionResponse(i.getId(), i.getScheduleId(), i.getEffectiveFrom(), i.getEffectiveTo())).toList());
    }
}
