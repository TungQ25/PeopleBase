package com.peoplebase.api.overtime.service;

import com.peoplebase.api.attendance.service.AttendanceDeviceFoundation;
import com.peoplebase.api.auth.service.AuthorizationService;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
@Slf4j
public class OvertimeAutomationService {
    private final JdbcTemplate jdbc;
    private final AttendanceDeviceFoundation access;
    private final OvertimeCalculationService calculations;
    private final OvertimeApprovalAuthority authority;
    private final PlatformTransactionManager transactions;
    private final Clock clock;
    public record Outcome(int calculated,int overdue,int failed) {}
    public Outcome processDay(long employee,LocalDate date,String username) {
        var details=jdbc.queryForList("""
            select d.id from overtime_request_details d join workflow_requests w on w.id=d.request_id
            where d.employee_id=? and d.work_date=? and w.status='APPROVED' and d.current_confirmation_no is null
              and upper(d.approved_span)<=? order by d.id
            """,Long.class,employee,date,Timestamp.from(clock.instant()));
        int calculated=0,overdue=0,failed=0;
        for(long detail:details)try {
            // Deadline is independent of whether the current Attendance source can be calculated.
            if(Boolean.TRUE.equals(tx().execute(s->deadline(employee,date,detail,username))))overdue++;
            tx().executeWithoutResult(s->{
                long request=jdbc.queryForObject("select request_id from overtime_request_details where id=?",Long.class,detail);
                calculations.calculate(employee,request,detail,username);
            });calculated++;
        }catch(RuntimeException error){failed++;log.warn("OT detail {} remains pending ({})",detail,error.getClass().getSimpleName());}
        return new Outcome(calculated,overdue,failed);
    }
    private boolean deadline(long employee,LocalDate date,long detail,String username) {
        var actor=access.lock(username);access.lockEmployee(employee);authority.calculate(actor,employee,date);
        var rows=jdbc.queryForList("""
            select d.last_confirmation_no,v.deadline from overtime_request_details d join overtime_confirmation_deadlines v on v.detail_id=d.id
            where d.id=? and d.employee_id=? and d.work_date=? and d.current_confirmation_no is null and v.deadline<=? for update of d
            """,detail,employee,date,Timestamp.from(clock.instant()));
        if(rows.isEmpty())return false;var row=rows.getFirst();int version=((Number)row.get("last_confirmation_no")).intValue();
        if(Boolean.TRUE.equals(jdbc.queryForObject("select exists(select from overtime_deadline_events where detail_id=? and confirmation_no=?)",Boolean.class,detail,version)))return false;
        long issue=jdbc.queryForObject("""
            insert into overtime_issues(detail_id,employee_id,code,blocking,details,created_by_id)
            values (?,?,'OVERDUE_CONFIRMATION',true,'Confirmation deadline reached; authorized confirmation is still required',?) returning id
            """,Long.class,detail,employee,actor.accountId());
        jdbc.update("insert into overtime_deadline_events(detail_id,confirmation_no,deadline,issue_id,actor_id,observed_at) values (?,?,?,?,?,?)",
                detail,version,row.get("deadline"),issue,actor.accountId(),Timestamp.from(clock.instant()));
        access.audit(actor,"OVERTIME_CONFIRMATION_OVERDUE","OvertimeDetail",detail,"Confirmation deadline reached",Map.of("issueId",Long.toString(issue),"confirmationVersion",Integer.toString(version)));
        return true;
    }
    private TransactionTemplate tx(){var tx=new TransactionTemplate(transactions);tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);return tx;}
}
