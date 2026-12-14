package com.peoplebase.api.attendance.service;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
public class ScheduleConsumerReconciliationService {
    private final JdbcTemplate jdbc;
    private final AttendanceDeviceFoundation access;
    private final Clock clock;
    public record Consumer(String kind,long id,String workflowStatus,String sourceStatus) {}
    public record Impact(String sourceType,Long correctionId,Integer revisionNo,Long scheduleId,String calendarType,List<Consumer> consumers) {}
    @Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED)
    public void refresh(long employee,LocalDate date,String username) {
        var actor=access.lock(username);access.staff(actor,employee,date,AttendanceCalculationService.CALCULATE,AttendanceCalculationService.PROTECTED);access.lockEmployee(employee);
        for(long correction:jdbc.queryForList("select id from current_schedule_source_corrections where employee_id=? and work_date=?",Long.class,employee,date))record(correction,employee,date,actor.accountId());
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void record(long correction,long employee,LocalDate date,long actorId) {
        int added=0;
        for(var row:consumers(correction,employee,date)) {
            String kind=(String)row.get("consumer_kind"),status=(String)row.get("source_status");long id=((Number)row.get("consumer_id")).longValue();
            // Mutable drafts/withdrawn drafts remain editable; only accepted benefit sources get durable links.
            if(!kind.equals("MISSING") && !Set.of("APPROVED","COMPLETED").contains(row.get("workflow_status")))continue;
            added+=jdbc.update("""
                insert into attendance_schedule_consumer_reviews(correction_id,consumer_kind,consumer_id,missing_request_id,leave_request_id,overtime_detail_id,status,actor_id,observed_at)
                values (?,?,?,?,?,?,?,?,?) on conflict do nothing
                """,correction,kind,id,kind.equals("MISSING")?id:null,kind.equals("LEAVE")?id:null,kind.equals("OVERTIME")?id:null,status,actorId,Timestamp.from(clock.instant()));
        }
        if(added>0) {
            String username=jdbc.queryForObject("select username from user_accounts where id=?",String.class,actorId);
            access.audit(access.actor(username),"ATTENDANCE_CONSUMER_SOURCE_REVIEWED","ScheduleSourceCorrection",correction,"Pin consumer dependencies without changing approved benefits",Map.of("employeeId",Long.toString(employee),"workDate",date.toString(),"links",Integer.toString(added)));
        }
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Impact read(long employee,LocalDate date,String username) {
        if(employee<1 || date==null || date.getYear()<1 || date.getYear()>9999)throw new com.peoplebase.api.common.exception.BusinessRuleException("Employee/ngày không hợp lệ.");
        var actor=access.actor(username);access.staff(actor,employee,date,AttendanceReadService.VIEW,AttendanceReadService.PROTECTED);
        var sources=jdbc.queryForList("select id,revision_no,schedule_id,calendar_type from current_schedule_source_corrections where employee_id=? and work_date=?",employee,date);
        if(sources.isEmpty())return new Impact("BASE",null,null,null,null,List.of());
        var source=sources.getFirst();long correction=((Number)source.get("id")).longValue();
        return new Impact("CORRECTED",correction,((Number)source.get("revision_no")).intValue(),((Number)source.get("schedule_id")).longValue(),(String)source.get("calendar_type"),
                consumers(correction,employee,date).stream().map(r->new Consumer((String)r.get("consumer_kind"),((Number)r.get("consumer_id")).longValue(),(String)r.get("workflow_status"),(String)r.get("source_status"))).toList());
    }
    private List<Map<String,Object>> consumers(long correction,long employee,LocalDate date) {
        return jdbc.queryForList("""
            select 'MISSING' consumer_kind,m.request_id consumer_id,w.status workflow_status,
             case when w.status='COMPLETED' and exists(select from attendance_logs l where l.missing_request_id=m.request_id and l.source='MANUAL') then 'APPLIED_LOG_HISTORY'
                  when pin.source_correction_id=? then 'CURRENT' else 'REQUIRES_REVIEW' end source_status
            from missing_attendance_requests m join workflow_requests w on w.id=m.request_id join scheduled_shifts s on s.id=m.scheduled_shift_id
             left join missing_attendance_schedule_sources pin on pin.request_id=m.request_id
            where m.target_employee_id=? and s.work_date=? and w.status not in ('REJECTED','CANCELLED')
            union all select distinct 'LEAVE',l.request_id,w.status,'REQUIRES_REVIEW' from leave_current_days l join workflow_requests w on w.id=l.request_id
             where l.employee_id=? and l.work_date=? and w.status in ('DRAFT','PENDING','APPROVED')
            union all select 'OVERTIME',d.id,w.status,'REQUIRES_REVIEW' from overtime_request_details d join workflow_requests w on w.id=d.request_id
             where d.employee_id=? and d.work_date=? and w.status in ('DRAFT','PENDING','APPROVED','COMPLETED') order by consumer_kind,consumer_id
            """,correction,employee,date,employee,date,employee,date);
    }
}
