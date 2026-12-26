package com.peoplebase.api.attendance.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
@Transactional(isolation=Isolation.READ_COMMITTED)
public class AttendanceAutomationQueue {
    private final AttendanceDeviceFoundation access;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;
    public record Claim(long id,long employee,LocalDate date,long sequence,UUID token,String reason) {}

    public List<Long> enqueue(long employee,LocalDate from,LocalDate to,UUID requestKey,String reason,String username) {
        if(employee<1 || from==null || to==null || requestKey==null || reason==null || reason.isBlank() || reason.length()>2000
                || from.getYear()<1 || to.getYear()>9999 || !to.isAfter(from) || from.plusDays(366).isBefore(to))
            throw new BusinessRuleException("Phạm vi yêu cầu tính lại không hợp lệ (1–366 ngày).");
        var actor=access.lock(username);access.lockEmployee(employee);var time=access.time();
        if(to.minusDays(1).isAfter(time.date()))throw new BusinessRuleException("Không xếp tính công cho ngày tương lai.");
        for(var date=from;date.isBefore(to);date=date.plusDays(1))
            access.staff(actor,employee,date,AttendanceCalculationService.CALCULATE,AttendanceCalculationService.PROTECTED);
        var payload=json.writeValueAsString(Map.of("from",from,"to",to,"reason",reason.strip()));
        var old=jdbc.queryForList("select actor_id,employee_id,payload=?::jsonb equal,task_ids from attendance_automation_commands where request_key=?",payload,requestKey);
        if(!old.isEmpty()) {
            var row=old.getFirst();
            if(((Number)row.get("actor_id")).longValue()!=actor.accountId() || ((Number)row.get("employee_id")).longValue()!=employee || !Boolean.TRUE.equals(row.get("equal")))throw new ConflictException("Mã yêu cầu đã dùng.");
            return jdbc.queryForList("select unnest(task_ids) from attendance_automation_commands where request_key=?",Long.class,requestKey);
        }
        var ids=new ArrayList<Long>();
        for(var date=from;date.isBefore(to);date=date.plusDays(1))ids.add(jdbc.queryForObject("""
            insert into attendance_automation_tasks(employee_id,work_date,available_at,requested_by_id,reason,requested_key)
            values (?,?,?,?,?,attendance_automation_source_key(?,?,?)) on conflict(employee_id,work_date) do update set requested_seq=attendance_automation_tasks.requested_seq+1,
            state=case when attendance_automation_tasks.state='RUNNING' then 'RUNNING' else 'READY' end,
            available_at=excluded.available_at,last_attempted_at=null,requested_by_id=excluded.requested_by_id,reason=excluded.reason,requested_key=excluded.requested_key returning id
            """,Long.class,employee,date,Timestamp.from(clock.instant()),actor.accountId(),reason.strip(),employee,date,Timestamp.from(clock.instant())));
        jdbc.update("insert into attendance_automation_commands(request_key,actor_id,employee_id,payload,task_ids) values (?,?,?,?::jsonb,?::bigint[])",
                requestKey,actor.accountId(),employee,payload,ids.toString().replace('[','{').replace(']','}'));
        access.audit(actor,"ATTENDANCE_AUTOMATION_ENQUEUED","Employee",employee,reason.strip(),Map.of("from",from.toString(),"to",to.toString(),"tasks",Integer.toString(ids.size()),"requestKey",requestKey.toString()));
        return List.copyOf(ids);
    }

    public List<Claim> claim(int limit,String username) {
        if(limit<1 || limit>100)throw new BusinessRuleException("Giới hạn xử lý từ 1 đến 100.");
        var actor=access.lock(username);var now=clock.instant();var claims=new ArrayList<Claim>();
        if(actor.grants().stream().noneMatch(g->AttendanceCalculationService.CALCULATE.equals(g.permission())))throw AuthorizationService.denied();
        var candidates=jdbc.query("""
            select id,employee_id,work_date,requested_seq,reason from attendance_automation_tasks
            where (state in ('READY','WAITING') and available_at<=?) or (state='RUNNING' and lease_until<=?) order by last_attempted_at nulls first,available_at,id
            """,(r,n)->new Claim(r.getLong(1),r.getLong(2),r.getObject(3,LocalDate.class),r.getLong(4),UUID.randomUUID(),r.getString(5)),Timestamp.from(now),Timestamp.from(now));
        for(var row:candidates) {
            if(!access.canStaff(actor,row.employee(),row.date(),AttendanceCalculationService.CALCULATE,AttendanceCalculationService.PROTECTED))continue;
            int changed=jdbc.update("""
                update attendance_automation_tasks set state='RUNNING',claim_token=?,claimed_seq=requested_seq,lease_until=? where id=?
                and ((state in ('READY','WAITING') and available_at<=?) or (state='RUNNING' and lease_until<=?))
                """,row.token(),Timestamp.from(now.plusSeconds(120)),row.id(),Timestamp.from(now),Timestamp.from(now));
            if(changed==1)claims.add(row);
            if(claims.size()==limit)break;
        }
        return List.copyOf(claims);
    }

    public record Due(long employee,LocalDate date,String key) {}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public List<Due> discover(LocalDate from,LocalDate to,String username) {
        if(from==null || to==null || !to.isAfter(from) || from.plusDays(366).isBefore(to))throw new BusinessRuleException("Khoảng scan không hợp lệ.");
        var actor=access.actor(username);var now=clock.instant();var rows=jdbc.query("""
            with days as (
              select employee_id,work_date from scheduled_shifts where work_date>=? and work_date<?
              union select employee_id,work_date from current_schedule_source_corrections where work_date>=? and work_date<?
              union select l.employee_id,(l.event_at at time zone s.business_timezone)::date from attendance_logs l
                join organization_settings s on s.effective_period @> (l.event_at at time zone s.business_timezone)::date
                where (l.event_at at time zone s.business_timezone)::date>=? and (l.event_at at time zone s.business_timezone)::date<?
            ) select d.employee_id,d.work_date,attendance_automation_source_key(d.employee_id,d.work_date,?) source_key
            from days d left join attendance_automation_tasks t on t.employee_id=d.employee_id and t.work_date=d.work_date
            where t.id is null or t.finished_key is distinct from attendance_automation_source_key(d.employee_id,d.work_date,?) order by d.employee_id,d.work_date
            """,(r,n)->new Due(r.getLong(1),r.getObject(2,LocalDate.class),r.getString(3)),from,to,from,to,from,to,Timestamp.from(now),Timestamp.from(now));
        return rows.stream().filter(r->access.canStaff(actor,r.employee(),r.date(),AttendanceCalculationService.CALCULATE,AttendanceCalculationService.PROTECTED)).toList();
    }

    @Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED)
    public void failed(Claim claim,String code,String username) {
        var actor=access.lock(username);access.staff(actor,claim.employee(),claim.date(),AttendanceCalculationService.CALCULATE,AttendanceCalculationService.PROTECTED);
        int changed=jdbc.update("update attendance_automation_tasks set state='WAITING',claim_token=null,claimed_seq=null,lease_until=null,last_attempted_at=?,available_at=? where id=? and claim_token=? and claimed_seq=? and employee_id=? and work_date=?",
                Timestamp.from(clock.instant()),Timestamp.from(clock.instant().plusSeconds(30)),claim.id(),claim.token(),claim.sequence(),claim.employee(),claim.date());
        if(changed==0)return; // A newer fenced claim owns recovery.
        jdbc.update("insert into attendance_automation_attempts(task_id,sequence_no,claim_token,actor_id,outcome,code,attempted_at) values (?,?,?,?,'FAILED',?,?)",
                claim.id(),claim.sequence(),claim.token(),actor.accountId(),code,Timestamp.from(clock.instant()));
        access.audit(actor,"ATTENDANCE_AUTOMATION_FAILED","AttendanceAutomationTask",claim.id(),"Source processing requires recovery",Map.of("code",code,"sequence",Long.toString(claim.sequence())));
    }

    @Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED)
    public void finishOvertime(Claim claim,boolean success,String username) {
        var actor=access.lock(username);access.staff(actor,claim.employee(),claim.date(),AttendanceCalculationService.CALCULATE,AttendanceCalculationService.PROTECTED);
        var now=clock.instant();
        int changed=jdbc.update("""
            update attendance_automation_tasks set
              state=case when requested_seq>claimed_seq then 'READY' when ? then 'DONE' else 'WAITING' end,
              completed_seq=case when ? then claimed_seq else completed_seq end,
              finished_key=case when ? then finished_key else null end,
              available_at=case when requested_seq>claimed_seq then available_at else ? end,
              last_attempted_at=?,claim_token=null,claimed_seq=null,lease_until=null
            where id=? and claimed_seq=? and claim_token=? and employee_id=? and work_date=? and state='RUNNING'
            """,success,success,success,Timestamp.from(now.plusSeconds(30)),Timestamp.from(now),
                claim.id(),claim.sequence(),claim.token(),claim.employee(),claim.date());
        if(changed==1 && !success)access.audit(actor,"ATTENDANCE_AUTOMATION_OT_RETRY","AttendanceAutomationTask",claim.id(),"OT source requires retry/reconciliation",Map.of("sequence",Long.toString(claim.sequence())));
    }

    public record TaskStatus(long taskId,long employeeId,LocalDate workDate,long requestedSequence,long completedSequence,String state,Instant availableAt) {}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public List<TaskStatus> status(long employee,LocalDate from,LocalDate to,String username) {
        if(employee<1 || from==null || to==null || from.getYear()<1 || to.getYear()>9999 || !to.isAfter(from) || from.plusDays(366).isBefore(to))throw new BusinessRuleException("Khoảng ngày không hợp lệ.");
        var actor=access.actor(username);
        for(var date=from;date.isBefore(to);date=date.plusDays(1))access.staff(actor,employee,date,AttendanceReadService.VIEW,AttendanceReadService.PROTECTED);
        return jdbc.query("select id,employee_id,work_date,requested_seq,completed_seq,state,available_at from attendance_automation_tasks where employee_id=? and work_date>=? and work_date<? order by work_date",
                (r,n)->new TaskStatus(r.getLong(1),r.getLong(2),r.getObject(3,LocalDate.class),r.getLong(4),r.getLong(5),r.getString(6),r.getTimestamp(7).toInstant()),employee,from,to);
    }
}
