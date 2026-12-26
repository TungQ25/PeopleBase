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
        var token=jdbc.queryForList("select claim_token,employee_id,work_date,claimed_seq from attendance_automation_tasks where id=? and state='RUNNING' for update",claim.id());
        if(token.isEmpty() || !claim.token().equals(token.getFirst().get("claim_token")) || ((Number)token.getFirst().get("employee_id")).longValue()!=claim.employee()
                || !((java.sql.Date)token.getFirst().get("work_date")).toLocalDate().equals(claim.date()) || ((Number)token.getFirst().get("claimed_seq")).longValue()!=claim.sequence())
            throw new ConflictException("Claim hoặc phạm vi đã thay đổi.");
        var run=calculations.calculate(claim.employee(),new CalculateRequest(claim.date(),claim.reason()),username);
        String outcome=run.status();
        jdbc.update("""
            insert into attendance_automation_attempts(task_id,sequence_no,claim_token,actor_id,outcome,source_type,base_run_id,corrected_run_id,attempted_at)
            values (?,?,?,?,?,?,?,?,?)
            """,claim.id(),claim.sequence(),claim.token(),actor.accountId(),outcome,run.sourceType(),"BASE".equals(run.sourceType())?run.id():null,
                "CORRECTED".equals(run.sourceType())?run.id():null,Timestamp.from(clock.instant()));
        var now=clock.instant();
        if ("CALCULATED".equals(outcome)) {
            // Snapshot attendance inputs here. Keep the claim recoverable until OT commits.
            jdbc.update("""
                update attendance_automation_tasks set finished_key=attendance_automation_source_key(employee_id,work_date,?),
                  last_attempted_at=?,lease_until=? where id=? and claim_token=?
                """,Timestamp.from(now),Timestamp.from(now),Timestamp.from(now.plusSeconds(120)),claim.id(),claim.token());
        } else {
            jdbc.update("""
                update attendance_automation_tasks set state=case when requested_seq>claimed_seq then 'READY' else 'WAITING' end,
                  claim_token=null,claimed_seq=null,lease_until=null,last_attempted_at=?,available_at=?
                  where id=? and claim_token=?
                """,Timestamp.from(now),Timestamp.from(now.plusSeconds(30)),claim.id(),claim.token());
        }
        access.audit(actor,"ATTENDANCE_AUTOMATION_PROCESSED","AttendanceAutomationTask",claim.id(),claim.reason(),Map.of("outcome",outcome,"sourceType",run.sourceType(),"runId",Objects.toString(run.id(),"")));
        return outcome;
    }
}
