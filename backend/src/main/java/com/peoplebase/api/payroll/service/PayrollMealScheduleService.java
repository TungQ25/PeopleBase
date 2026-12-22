package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.dto.PayrollMealScheduleDtos.*;
import com.peoplebase.api.payroll.repository.PayrollMealScheduleStore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Clock;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
public class PayrollMealScheduleService {
    private final PayrollFoundation foundation;
    private final PayrollPolicyDecision decisions;
    private final PayrollMealScheduleStore store;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public List<Policy> list(@Positive long policy, String username) {
        foundation.viewConfiguration(username);
        return store.list(policy);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Policy register(@Positive long policy, @NotNull @Valid Register input, String username) {
        var authority = foundation.lockCommand(username, PayrollFoundation.Command.MANAGE_WORK_CREDIT_POLICY);
        if (jdbc.queryForList("select id from work_credit_policies where id=? for update", Long.class, policy).isEmpty())
            throw new ResourceNotFoundException("Không tìm thấy chính sách công.");
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from payroll_source_snapshots where work_credit_policy_id=?)
                    or exists(select from payroll_meal_schedule_policies where work_credit_policy_id=? and schedule_id=?)
                """, Boolean.class,policy,policy,input.scheduleId())))
            throw new ConflictException("Chính sách đã có snapshot hoặc đã có phân loại lịch này; cần phiên bản mới.");
        if (jdbc.queryForList("select id from work_schedules where id=? for share", Long.class,input.scheduleId()).isEmpty()
                || !decisions.lockDecision(input.decisionAssetId(),authority.actorId(),clock.instant()))
            throw new BusinessRuleException("Lịch hoặc chứng từ phê duyệt không hợp lệ.");
        long id = store.append(policy,input,authority.actorId(),clock.instant());
        foundation.audit(authority,policy,input.reason(),Map.of(),Map.of("mealSchedulePolicyId",Long.toString(id),
                "scheduleId",input.scheduleId().toString(),"fullTime",input.fullTime().toString(),
                "decisionAssetId",input.decisionAssetId().toString()));
        return store.list(policy).stream().filter(p -> p.id()==id).findFirst().orElseThrow();
    }
}
