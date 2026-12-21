package com.peoplebase.api.overtime.service;

import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.employee.service.EmployeeIdentityService.BusinessDateContext;
import com.peoplebase.api.overtime.dto.OvertimePolicyDtos.*;
import com.peoplebase.api.overtime.enums.*;
import com.peoplebase.api.overtime.repository.OvertimePolicyStore;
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
@Transactional(isolation=Isolation.READ_COMMITTED)
public class OvertimePolicyService {
    public static final String MANAGE = "overtime.manage_policy";
    private final OvertimePolicyStore store;
    private final AuthorizationService auth;
    private final UserAccountRepository accounts;
    private final EmployeeIdentityService calendar;
    private final EntityManager em;
    private final Clock clock;

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public List<Policy> list(LocalDate on, String code, String username) {
        require(username);
        return store.list(on,code==null ? null : code.trim().toUpperCase(Locale.ROOT));
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public PolicyContext context(String username) {
        require(username);
        return new PolicyContext(calendar.businessDateContext(clock).date(),store.schedules());
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Policy find(long id, String username) {
        require(username);
        return store.find(id);
    }

    public Policy publish(@NotNull @Valid Publish input, String username) {
        long actor = lock(username);
        var retry = store.replay(input.requestKey(),actor,"PUBLISH",null,input);
        if (retry.isPresent()) return retry.get();
        var now = calendar.lockBusinessDate(clock);
        var start = input.effectiveFrom();
        if (start.isBefore(now.date()) || start.getYear()>9999 || input.effectiveTo()!=null
                && (!input.effectiveTo().isAfter(start) || input.effectiveTo().getYear()>9999))
            throw new BusinessRuleException("Khoảng hiệu lực chính sách OT không hợp lệ.");
        calendar.lockSettingsAt(start,clock);
        validate(input,actor,now.checkedAt());
        String code = input.code().toUpperCase(Locale.ROOT);
        var previous = store.latest(code).orElse(null);
        if (!Objects.equals(previous==null ? null : previous.id(),input.previousPolicyId()))
            throw new ConflictException("Phiên bản chính sách trước không khớp.");
        if (previous!=null && !start.isAfter(previous.start()))
            throw new ConflictException("Phiên bản mới phải có ngày bắt đầu sau phiên bản trước.");
        input.windows().stream().map(Window::scheduleId).distinct().sorted().forEach(id -> store.lockSchedule(id,start));
        if (previous!=null && (previous.end()==null || previous.end().isAfter(start)))
            store.close(previous.id(),start);
        for (var w : input.windows()) store.checkScope(w,start,input.effectiveTo());
        long id = store.publish(input,code,previous==null ? 1 : previous.number()+1,actor,now.checkedAt());
        return finish(id,input.requestKey(),input,input.reason(),"PUBLISH",username,actor,now,
                previous==null ? Map.of() : Map.of("previousPolicyId",Long.toString(previous.id()),
                        "effectiveTo",Objects.toString(previous.end(),"OPEN")));
    }

    public Policy close(long id, @NotNull @Valid Close input, String username) {
        long actor = lock(username);
        var retry = store.replay(input.requestKey(),actor,"CLOSE",id,input);
        if (retry.isPresent()) return retry.get();
        var now = calendar.lockBusinessDate(clock);
        var before = store.find(id);
        var latest = store.latest(before.code()).orElseThrow();
        if (latest.id()!=id || latest.end()!=null)
            throw new ConflictException("Chỉ có thể đóng phiên bản mới nhất còn mở.");
        if (input.effectiveTo().isBefore(now.date()) || !input.effectiveTo().isAfter(before.effectiveFrom())
                || input.effectiveTo().getYear()>9999)
            throw new BusinessRuleException("Ngày kết thúc hiệu lực không hợp lệ.");
        store.close(id,input.effectiveTo());
        return finish(id,input.requestKey(),input,input.reason(),"CLOSE",username,actor,now,Map.of("effectiveTo","OPEN"));
    }

    private void validate(Publish input, long actor, Instant now) {
        var limits = input.limits();
        if (limits.yearMinutes()!=null && limits.yearMinutes()>12000 && limits.evidenceAssetId()==null)
            throw new BusinessRuleException("Hạn mức trên 200 giờ/năm cần chứng từ ngoại lệ.");
        if (limits.evidenceAssetId()!=null) store.evidence(limits.evidenceAssetId(),actor,now);
        var conversions = EnumSet.noneOf(OvertimeDayContext.class);
        for (var c : input.conversions()) {
            if (!conversions.add(c.dayContext())) throw new BusinessRuleException("Trùng quy đổi cho một loại ngày.");
            store.evidence(c.evidenceAssetId(),actor,now);
        }
        var needed = EnumSet.noneOf(OvertimeDayContext.class);
        record Group(long schedule, OvertimeDayContext context, OvertimeCompensationType type) {}
        var ends = new HashMap<Group,LocalTime>();
        for (var w : input.windows().stream().sorted(Comparator.comparing(Window::startTime)).toList()) {
            var start = w.startTime();
            var end = w.endTime();
            if (start.isBefore(LocalTime.of(6,0)) || end.isAfter(LocalTime.of(22,0)) || !start.isBefore(end)
                    || start.getNano()%1000!=0 || end.getNano()%1000!=0)
                throw new BusinessRuleException("Khung OT phải trong 06:00–22:00, chính xác tối đa đến micro giây.");
            if (input.minDetailMinutes()!=null && Duration.between(start,end).toMinutes()<input.minDetailMinutes())
                throw new BusinessRuleException("Khung OT ngắn hơn thời lượng chi tiết tối thiểu.");
            if ((w.compensationType()==OvertimeCompensationType.PAID)!=(w.paidMultiplier()!=null))
                throw new BusinessRuleException("Chỉ khung trả tiền được phép và bắt buộc có hệ số lương.");
            if (w.compensationType()==OvertimeCompensationType.COMPENSATORY_LEAVE) needed.add(w.dayContext());
            var prior = ends.put(new Group(w.scheduleId(),w.dayContext(),w.compensationType()),end);
            if (prior!=null && start.isBefore(prior)) throw new BusinessRuleException("Khung OT trùng nhau.");
        }
        if (!needed.equals(conversions)) throw new BusinessRuleException("Quy đổi phải khớp các loại ngày có khung nghỉ bù.");
    }

    private long require(String username) {
        var access = auth.access(username);
        auth.requireOrganization(access,MANAGE);
        return access.accountId();
    }

    private long lock(String username) {
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        long actor = require(username);
        accounts.lockById(actor).orElseThrow(AuthorizationService::denied);
        if (require(username)!=actor) throw AuthorizationService.denied();
        return actor;
    }

    private Policy finish(long id, UUID key, Input input, String reason, String operation, String username,
                          long actor, BusinessDateContext now, Map<String,String> before) {
        var result = store.find(id);
        store.record(key,actor,operation,input,result);
        var current = calendar.lockBusinessDate(clock);
        if (!current.date().equals(now.date()) || !current.settingsId().equals(now.settingsId()))
            throw new ConflictException("Ngày nghiệp vụ hoặc cấu hình đã thay đổi.");
        if (require(username)!=actor) throw AuthorizationService.denied();
        var audit = new AuditLog();
        audit.setActor(accounts.getReferenceById(actor));
        audit.setActorUsername(username);
        audit.setAction("OVERTIME_POLICY_"+operation);
        audit.setEntityType("OvertimePolicy");
        audit.setEntityId(id);
        audit.setReason(reason.trim());
        audit.setOccurredAt(LocalDateTime.ofInstant(current.checkedAt(),ZoneOffset.UTC));
        if (!before.isEmpty()) audit.setBeforeData(new AuditData(1,before));
        audit.setAfterData(new AuditData(1,Map.of("code",result.code(),"revision",Integer.toString(result.revision()),
                "effectiveFrom",result.effectiveFrom().toString(),"effectiveTo",Objects.toString(result.effectiveTo(),"OPEN"),
                "settingsId",now.settingsId().toString(),"requestKey",key.toString())));
        em.persist(audit);
        em.flush();
        return result;
    }
}
