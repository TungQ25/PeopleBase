package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.*;
import com.peoplebase.api.payroll.repository.*;
import com.peoplebase.api.payroll.service.PayrollRunFoundation.Action;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;
import tools.jackson.databind.ObjectMapper;

@Service
@Validated
@RequiredArgsConstructor
public class PayrollCorrectionWorkflowService {
    private final PayrollRunStore runs;
    private final PayrollRunFoundation access;
    private final PayrollRunService commands;
    private final PayrollInputLockService locks;
    private final PayrollIssueStore issues;
    private final PayrollFoundation audit;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Opening open(@Positive long period,@NotNull @Valid Open input,String username) {
        runs.reserve();long actor=access.begin(username,Action.RECALCULATE,true);
        var header=runs.period(period,true);var authority=access.authorize(username,header,Action.RECALCULATE);
        var payload=json.writeValueAsString(input);
        var previous=jdbc.query("select result,period_id=? and actor_id=? and payload=cast(? as jsonb) from payroll_correction_openings where request_key=?",
                (r,n)->{
            if(!r.getBoolean(2)) throw new ConflictException("Mã lệnh đã được sử dụng.");
            return json.readValue(r.getString(1),Opening.class);
        },period,actor,payload,input.requestKey());
        if(!previous.isEmpty()) return previous.getFirst();
        if(header.revision()!=input.expectedRevision() || !Objects.equals(header.snapshotVersion(),input.expectedSnapshotVersion())
                || header.selectedRunId()!=null || !Set.of("INPUT_LOCKED","CALCULATED","IN_REVIEW").contains(header.status())
                || !input.expectedFingerprint().equals(jdbc.queryForObject("select payroll_source_observation_key(?)",String.class,period)))
            throw new ConflictException("Nguồn hoặc phiên bản kỳ lương đã đổi, cần đối chiếu lại.");
        if(header.currentRunId()!=null) {
            if(input.expectedRunVersion()==null) throw new BusinessRuleException("Cần phiên bản Run hiện hành.");
            commands.recalculate(period,new com.peoplebase.api.payroll.dto.PayrollRunDtos.Change(input.requestKey(),header.revision(),
                    header.snapshotVersion(),input.expectedRunVersion(),input.reason(),null),username);
        } else {
            if(input.expectedRunVersion()!=null) throw new BusinessRuleException("Kỳ chưa có Run hiện hành.");
            locks.change(period,PayrollInputLockFoundation.Action.UNLOCK,
                    new com.peoplebase.api.payroll.dto.PayrollInputLockDtos.Change(header.snapshotVersion(),input.reason()),username);
        }
        var updated=runs.period(period,false);
        var result=new Opening(input.requestKey(),period,header.snapshotId(),header.currentRunId(),updated.revision());
        jdbc.update("""
                insert into payroll_correction_openings(request_key,period_id,old_snapshot_id,old_run_id,actor_id,payload,result)
                values (?,?,?,?,?,cast(? as jsonb),cast(? as jsonb))
                """,input.requestKey(),period,header.snapshotId(),header.currentRunId(),actor,payload,json.writeValueAsString(result));
        // The stale baseline is detached and cannot execute again. Fresh capture still runs every readiness gate.
        for(long issue:jdbc.queryForList("""
                select id from payroll_issues where period_id=? and origin='SYSTEM' and code='SOURCE_STALE'
                  and resolved_at is null and (run_id is null or run_id=?::bigint) for update
                """,Long.class,period,header.currentRunId())) {
            issues.resolve(issue,actor,input.reason(),null,null);issues.event(issue,"RESOLVE",actor,input.reason(),null);
        }
        if(!authority.equals(access.authorize(username,updated,Action.RECALCULATE))) throw AuthorizationService.denied();
        audit.recordAudit(actor,"PAYROLL_CORRECTION_OPENED","PayrollPeriod",period,input.reason(),
                Map.of("snapshotId",header.snapshotId().toString()),Map.of("requestKey",input.requestKey().toString(),"status","OPEN"));
        return result;
    }
}
