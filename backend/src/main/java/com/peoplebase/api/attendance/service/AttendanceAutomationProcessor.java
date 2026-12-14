package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendanceCalculationDtos.CalculateRequest;
import com.peoplebase.api.common.exception.ConflictException;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
public class AttendanceAutomationProcessor {
    private final AttendanceDeviceFoundation access;
    private final AttendanceCalculationService calculations;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    @Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED)
    public String process(AttendanceAutomationQueue.Claim claim,String username) {
        var actor=access.lock(username);
        access.staff(actor,claim.employee(),claim.date(),AttendanceCalculationService.CALCULATE,AttendanceCalculationService.PROTECTED);
        var token=jdbc.queryForList("select claim_token from attendance_automation_tasks where id=? and state='RUNNING' for update",UUID.class,claim.id());
        if(token.isEmpty() || !claim.token().equals(token.getFirst()))throw new ConflictException("Claim đã được worker khác nhận lại.");
        var run=calculations.calculate(claim.employee(),new CalculateRequest(claim.date(),claim.reason()),username);
        String outcome=run.status();
        jdbc.update("""
            insert into attendance_automation_attempts(task_id,sequence_no,claim_token,actor_id,outcome,source_type,base_run_id,corrected_run_id,attempted_at)
            values (?,?,?,?,?,?,?,?,?)
            """,claim.id(),claim.sequence(),claim.token(),actor.accountId(),outcome,run.sourceType(),"BASE".equals(run.sourceType())?run.id():null,
                "CORRECTED".equals(run.sourceType())?run.id():null,Timestamp.from(clock.instant()));
        boolean done="CALCULATED".equals(outcome);
        jdbc.update("""
            update attendance_automation_tasks set completed_seq=case when ? then ? else completed_seq end,
              state=case when requested_seq>? then 'READY' when ? then 'DONE' else 'WAITING' end,
              claim_token=null,lease_until=null,available_at=?,finished_key=case when ? then attendance_automation_source_key(employee_id,work_date,?) else finished_key end
              where id=? and claim_token=?
            """,done,claim.sequence(),claim.sequence(),done,Timestamp.from(clock.instant().plusSeconds(30)),done,Timestamp.from(clock.instant()),claim.id(),claim.token());
        access.audit(actor,"ATTENDANCE_AUTOMATION_PROCESSED","AttendanceAutomationTask",claim.id(),claim.reason(),Map.of("outcome",outcome,"sourceType",run.sourceType(),"runId",Objects.toString(run.id(),"")));
        return outcome;
    }
}
