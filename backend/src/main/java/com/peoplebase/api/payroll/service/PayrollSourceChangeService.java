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
public class PayrollSourceChangeService {
    private final PayrollRunStore runs;
    private final PayrollRunFoundation access;
    private final PayrollFoundation audit;
    private final PayrollIssueStore issues;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Detection read(@Positive long period,String username) {
        access.begin(username,Action.VIEW,false);
        var header=runs.period(period,false);access.authorize(username,header,Action.VIEW);
        var result=inspect(null,header);
        access.authorize(username,header,Action.VIEW,employees(result));
        return result;
    }

    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Detection detect(@Positive long period,@NotNull @Valid Detect input,String username) {
        runs.reserve();long actor=access.begin(username,Action.RECONCILE,true);
        var header=runs.period(period,true);var authority=access.authorize(username,header,Action.RECONCILE);
        var payload=json.writeValueAsString(input);
        var previous=jdbc.query("""
                select result,period_id=? and actor_id=? and payload=cast(? as jsonb) matches
                from payroll_source_observations where request_key=?
                """,(r,n)->{
            if(!r.getBoolean(2)) throw new ConflictException("Mã lệnh đã được sử dụng.");
            return json.readValue(r.getString(1),Detection.class);
        },period,actor,payload,input.requestKey());
        if(!previous.isEmpty()) {
            access.authorize(username,header,Action.RECONCILE,employees(previous.getFirst()));
            return previous.getFirst();
        }
        if(header.revision()!=input.expectedRevision()) throw new ConflictException("Phiên bản kỳ lương đã đổi.");
        var result=inspect(input.requestKey(),header);
        authority=access.authorize(username,header,Action.RECONCILE,employees(result));
        if(!result.changes().isEmpty() && header.snapshotId()!=null && !result.stage().equals("AFTER_APPROVAL"))
            issues.system(period,header.currentRunId(),null,com.peoplebase.api.payroll.dto.PayrollIssueDtos.Code.SOURCE_STALE,
                    "Source observation "+input.requestKey()+" detected authoritative source changes",actor,input.reason());
        jdbc.update("""
                insert into payroll_source_observations(request_key,period_id,snapshot_id,run_id,actor_id,payload,result,fingerprint)
                values (?,?,?,?,?,cast(? as jsonb),cast(? as jsonb),?)
                """,input.requestKey(),period,header.snapshotId(),result.runId(),actor,payload,json.writeValueAsString(result),result.fingerprint());
        if(!authority.equals(access.authorize(username,runs.period(period,false),Action.RECONCILE,employees(result)))) throw AuthorizationService.denied();
        audit.recordAudit(actor,"PAYROLL_SOURCE_CHANGE_DETECTED","PayrollPeriod",period,input.reason(),Map.of(),
                Map.of("requestKey",input.requestKey().toString(),"stage",result.stage(),"changes",Integer.toString(result.changes().size()),"fingerprint",result.fingerprint()));
        return result;
    }

    private Detection inspect(UUID key,com.peoplebase.api.payroll.dto.PayrollRunDtos.Period header) {
        var changes=header.snapshotId()==null?List.<SourceChange>of():jdbc.query("select * from payroll_source_changes(?) order by kind,employee_id,reference_id,code",
                (r,n)->new SourceChange(r.getString(1),r.getObject(2,Long.class),r.getObject(3,Long.class),r.getString(4)),header.snapshotId());
        String stage=header.selectedRunId()!=null?"AFTER_APPROVAL":header.currentRunId()!=null?"AFTER_RUN":"BEFORE_RUN";
        String fingerprint=jdbc.queryForObject("select payroll_source_observation_key(?)",String.class,header.periodId());
        return new Detection(key,header.periodId(),header.revision(),header.snapshotId(),
                header.selectedRunId()!=null?header.selectedRunId():header.currentRunId(),stage,fingerprint,changes);
    }
    private List<Long> employees(Detection result) {
        return result.changes().stream().map(SourceChange::employeeId).filter(Objects::nonNull).distinct().toList();
    }
}
