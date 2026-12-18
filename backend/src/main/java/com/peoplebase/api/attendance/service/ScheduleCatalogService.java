package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.ScheduleCatalogDtos.*;
import com.peoplebase.api.attendance.entity.*;
import com.peoplebase.api.attendance.enums.AttendanceSlot;
import com.peoplebase.api.attendance.repository.*;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import com.peoplebase.api.common.util.TextNormalizer;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ScheduleCatalogService {
    public static final String MANAGE_SCHEDULE = "attendance.manage_schedule";

    private final ShiftRepository shifts;
    private final ShiftRevisionRepository revisions;
    private final WorkScheduleRepository schedules;
    private final WorkScheduleDayRepository days;
    private final UserAccountRepository accounts;
    private final AuthorizationService authorization;
    private final EntityManager em;

    public List<ShiftResponse> listShifts(LocalDate effectiveOn, String username) {
        requireAccess(username);
        if (effectiveOn != null) requireFinite(effectiveOn);
        var catalog = shifts.findAllByOrderByCodeAsc();
        if (catalog.isEmpty()) return List.of();
        var byShift = revisions.findByShiftIdInOrderByShiftIdAscRevisionNoAsc(
                catalog.stream().map(Shift::getId).toList()).stream()
                .filter(r -> effectiveOn == null || covers(r, effectiveOn))
                .collect(Collectors.groupingBy(ShiftRevision::getShiftId));
        return catalog.stream().filter(s -> effectiveOn == null || byShift.containsKey(s.getId()))
                .map(s -> shiftResponse(s, byShift.getOrDefault(s.getId(), List.of()))).toList();
    }

    public ShiftResponse getShift(Long id, LocalDate effectiveOn, String username) {
        requireAccess(username);
        if (effectiveOn != null) requireFinite(effectiveOn);
        Shift shift = shift(id);
        var selected = revisions.findByShiftIdOrderByRevisionNoAsc(id).stream()
                .filter(r -> effectiveOn == null || covers(r, effectiveOn)).toList();
        return shiftResponse(shift, selected);
    }

    public List<WorkScheduleResponse> listSchedules(String username) {
        requireAccess(username);
        var catalog = schedules.findAllByOrderByCodeAscRevisionNoAsc();
        if (catalog.isEmpty()) return List.of();
        var bySchedule = days.findDays(catalog.stream().map(WorkSchedule::getId).toList()).stream()
                .collect(Collectors.groupingBy(d -> d.getId().getScheduleId()));
        return catalog.stream().map(s -> scheduleResponse(s, bySchedule.getOrDefault(s.getId(), List.of()))).toList();
    }

    public WorkScheduleResponse getSchedule(Long id, String username) {
        requireAccess(username);
        WorkSchedule schedule = schedules.findById(id).orElseThrow(() -> missing("lịch làm việc", id));
        return scheduleResponse(schedule, days.findDays(List.of(id)));
    }

    @Transactional
    public ShiftResponse createShift(@NotNull @Valid ShiftCreateRequest request, String username) {
        Access access = lockAndRequireAccess(username);
        validateRevision(request);
        String code = TextNormalizer.code(request.code());
        if (shifts.existsByCode(code)) throw new ConflictException("Mã ca làm đã tồn tại.");
        Shift shift = new Shift();
        shift.setCode(code);
        shift.setName(TextNormalizer.required(request.name()));
        shift.setSlot(request.slot());
        shifts.save(shift);

        ShiftRevision revision = new ShiftRevision();
        revision.setShiftId(shift.getId());
        revision.setRevisionNo(1);
        revision.setEffectiveFrom(request.effectiveFrom());
        revision.setEffectiveTo(request.effectiveTo());
        revision.setStartTime(request.startTime());
        revision.setEndTime(request.endTime());
        revision.setCheckinFrom(request.checkinFrom());
        revision.setCheckinTo(request.checkinTo());
        revision.setCheckoutFrom(request.checkoutFrom());
        revision.setCheckoutTo(request.checkoutTo());
        revision.setLateGraceMinutes(request.lateGraceMinutes());
        revision.setEarlyGraceMinutes(request.earlyGraceMinutes());
        revision.setCreatedById(access.accountId());
        revisions.save(revision);
        audit(access, "SHIFT_CREATED", "Shift", shift.getId(), request.reason(), Map.of(
                "code", code, "revisionId", revision.getId().toString(), "revisionNo", "1",
                "slot", shift.getSlot().name(), "effectiveFrom", revision.getEffectiveFrom().toString()));
        em.flush();
        return shiftResponse(shift, List.of(revision));
    }

    @Transactional
    public WorkScheduleResponse createSchedule(@NotNull @Valid WorkScheduleCreateRequest request, String username) {
        Access access = lockAndRequireAccess(username);
        String code = TextNormalizer.code(request.code());
        if (schedules.existsByCode(code)) throw new ConflictException("Mã lịch làm việc đã tồn tại.");
        Set<String> slots = new HashSet<>();
        Map<Long, List<ShiftRevision>> sourceRevisions = new HashMap<>();
        for (var day : request.days()) {
            if (!slots.add(day.weekday() + ":" + day.slot()))
                throw new BusinessRuleException("Mỗi weekday chỉ có một ca cho mỗi slot.");
            if (shift(day.shiftId()).getSlot() != day.slot())
                throw new BusinessRuleException("Slot của ca làm không khớp pattern.");
            var available = sourceRevisions.computeIfAbsent(day.shiftId(), revisions::findByShiftIdOrderByRevisionNoAsc);
            if (available.isEmpty()) throw new BusinessRuleException("Ca làm chưa có revision cấu hình.");
        }
        validateWorkHours(request.days(), sourceRevisions, null, code);
        validateAmbiguity(request.days(), sourceRevisions);
        WorkSchedule schedule = new WorkSchedule();
        schedule.setCode(code);
        schedule.setName(TextNormalizer.required(request.name()));
        schedule.setRevisionNo(1);
        schedule.setCreatedById(access.accountId());
        schedules.save(schedule);
        List<WorkScheduleDay> pattern = new ArrayList<>();
        for (var day : request.days()) {
            WorkScheduleDay row = new WorkScheduleDay();
            row.setId(new WorkScheduleDayId(schedule.getId(), day.weekday(), day.slot()));
            row.setShiftId(day.shiftId());
            em.persist(row);
            pattern.add(row);
        }
        audit(access, "WORK_SCHEDULE_CREATED", "WorkSchedule", schedule.getId(), request.reason(), Map.of(
                "code", code, "revisionNo", "1", "dayCount", Integer.toString(pattern.size())));
        em.flush();
        return scheduleResponse(schedule, pattern);
    }

    private Access requireAccess(String username) {
        Access access = authorization.access(username);
        authorization.requireOrganization(access, MANAGE_SCHEDULE);
        return access;
    }

    private Access lockAndRequireAccess(String username) {
        // Same order as Auth policy writers: owner -> actor -> catalog rows -> audit.
        // Shared catalogs are low-volume; this also serializes create/duplicate checks.
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        Access access = requireAccess(username);
        accounts.lockById(access.accountId()).orElseThrow(AuthorizationService::denied);
        return requireAccess(username);
    }

    void validateRevision(ShiftCreateRequest r) {
        requireFinite(r.effectiveFrom());
        if (r.effectiveTo() != null) {
            requireFinite(r.effectiveTo());
            if (!r.effectiveTo().isAfter(r.effectiveFrom()))
                throw new BusinessRuleException("effectiveTo phải sau effectiveFrom (khoảng nửa mở).");
        }
        if (!r.startTime().isBefore(r.endTime())
                || r.checkinFrom().isAfter(r.startTime()) || r.checkinTo().isBefore(r.startTime())
                || !r.checkinFrom().isBefore(r.checkinTo())
                || r.checkoutFrom().isAfter(r.endTime()) || r.checkoutTo().isBefore(r.endTime())
                || !r.checkoutFrom().isBefore(r.checkoutTo()))
            throw new BusinessRuleException("Giờ ca/cửa sổ matching không hợp lệ; V1 không hỗ trợ ca qua đêm.");
        // PostgreSQL TIME rounds to microseconds. Reject precision loss before validating overlap.
        for (var time : List.of(r.startTime(), r.endTime(), r.checkinFrom(), r.checkinTo(), r.checkoutFrom(), r.checkoutTo())) {
            if (time.getNano() % 1000 != 0)
                throw new BusinessRuleException("Giờ ca chỉ hỗ trợ độ chính xác microsecond.");
        }
    }

    static void validateWorkHours(
            List<WorkScheduleDayRequest> pattern, Map<Long, List<ShiftRevision>> sources,
            LocalDate availableFrom, String schedule) {
        Map<Short, Long> afternoons = new HashMap<>();
        for (var day : pattern) {
            if (day.slot() == AttendanceSlot.AFTERNOON_SHIFT) afternoons.put(day.weekday(), day.shiftId());
        }
        for (var day : pattern) {
            if (day.slot() != AttendanceSlot.MORNING_SHIFT || !afternoons.containsKey(day.weekday())) continue;
            for (var morning : sources.get(day.shiftId())) {
                for (var afternoon : sources.get(afternoons.get(day.weekday()))) {
                    if (!morning.getEndTime().isAfter(afternoon.getStartTime())) continue;
                    LocalDate first = morning.getEffectiveFrom().isAfter(afternoon.getEffectiveFrom())
                            ? morning.getEffectiveFrom() : afternoon.getEffectiveFrom();
                    if (availableFrom != null && availableFrom.isAfter(first)) first = availableFrom;
                    LocalDate workDate = first.with(TemporalAdjusters.nextOrSame(DayOfWeek.of(day.weekday())));
                    if (covers(morning, workDate) && covers(afternoon, workDate)) {
                        throw new BusinessRuleException("Lịch " + schedule + ": ca sáng phải kết thúc trước hoặc đúng lúc "
                                + "bắt đầu ca chiều vào Thứ " + (day.weekday() + 1) + " (" + workDate + ").");
                    }
                }
            }
        }
    }

    void validateAmbiguity(List<WorkScheduleDayRequest> pattern, Map<Long, List<ShiftRevision>> sources) {
        for (int i = 0; i < pattern.size(); i++) {
            for (int j = i + 1; j < pattern.size(); j++) {
                var a = pattern.get(i);
                var b = pattern.get(j);
                if (!a.weekday().equals(b.weekday())) continue;
                for (var left : sources.get(a.shiftId())) {
                    for (var right : sources.get(b.shiftId())) {
                        boolean datesOverlap = (left.getEffectiveTo() == null || right.getEffectiveFrom().isBefore(left.getEffectiveTo()))
                                && (right.getEffectiveTo() == null || left.getEffectiveFrom().isBefore(right.getEffectiveTo()));
                        if (datesOverlap && (windowsOverlap(left.getCheckinFrom(), left.getCheckinTo(), right.getCheckinFrom(), right.getCheckinTo())
                                || windowsOverlap(left.getCheckoutFrom(), left.getCheckoutTo(), right.getCheckoutFrom(), right.getCheckoutTo())))
                            throw new BusinessRuleException("Cửa sổ cùng event type gây ambiguity giữa các ca cùng weekday.");
                    }
                }
            }
        }
    }

    private boolean windowsOverlap(java.time.LocalTime from, java.time.LocalTime to,
                                   java.time.LocalTime otherFrom, java.time.LocalTime otherTo) {
        // Both endpoints are candidate matching times; a shared endpoint is ambiguous too.
        return !to.isBefore(otherFrom) && !otherTo.isBefore(from);
    }

    private static boolean covers(ShiftRevision revision, LocalDate date) {
        return !date.isBefore(revision.getEffectiveFrom())
                && (revision.getEffectiveTo() == null || date.isBefore(revision.getEffectiveTo()));
    }

    private void requireFinite(LocalDate date) {
        if (date.equals(LocalDate.MIN) || date.equals(LocalDate.MAX))
            throw new BusinessRuleException("Ngày hiệu lực phải hữu hạn.");
    }

    private Shift shift(Long id) {
        return shifts.findById(id).orElseThrow(() -> missing("ca làm", id));
    }

    private ResourceNotFoundException missing(String type, Long id) {
        return new ResourceNotFoundException("Không tìm thấy " + type + " id=" + id);
    }

    private ShiftResponse shiftResponse(Shift shift, List<ShiftRevision> source) {
        return new ShiftResponse(shift.getId(), shift.getCode(), shift.getName(), shift.getSlot(), source.stream().map(r ->
                new ShiftRevisionResponse(r.getId(), r.getRevisionNo(), r.getEffectiveFrom(), r.getEffectiveTo(),
                        r.getStartTime(), r.getEndTime(), r.getCheckinFrom(), r.getCheckinTo(), r.getCheckoutFrom(), r.getCheckoutTo(),
                        r.getLateGraceMinutes(), r.getEarlyGraceMinutes(), r.getCreatedById(), r.getCreatedAt())).toList());
    }

    private WorkScheduleResponse scheduleResponse(WorkSchedule schedule, List<WorkScheduleDay> pattern) {
        var ordered = pattern.stream().sorted(Comparator.comparing((WorkScheduleDay d) -> d.getId().getWeekday())
                .thenComparing(d -> d.getId().getSlot())).map(d ->
                new WorkScheduleDayResponse(d.getId().getWeekday(), d.getId().getSlot(), d.getShiftId())).toList();
        return new WorkScheduleResponse(schedule.getId(), schedule.getCode(), schedule.getRevisionNo(), schedule.getName(),
                ordered, schedule.getCreatedById(), schedule.getCreatedAt(), schedule.getAvailableFrom());
    }

    private void audit(Access access, String action, String type, Long id, String reason, Map<String, String> facts) {
        AuditLog entry = new AuditLog();
        UserAccount actor = em.getReference(UserAccount.class, access.accountId());
        entry.setActor(actor);
        entry.setActorUsername(actor.getUsername());
        entry.setAction(action);
        entry.setEntityType(type);
        entry.setEntityId(id);
        entry.setReason(TextNormalizer.required(reason));
        entry.setAfterData(new AuditData(1, facts));
        entry.setOccurredAt(LocalDateTime.now(ZoneOffset.UTC));
        em.persist(entry);
    }
}
