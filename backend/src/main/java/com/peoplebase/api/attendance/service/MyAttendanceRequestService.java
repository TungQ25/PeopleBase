package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.MyAttendanceRequestDtos.*;
import com.peoplebase.api.attendance.dto.AttendanceReadDtos.Page;
import com.peoplebase.api.attendance.dto.MissingAttendanceDtos;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.auth.service.WorkflowGrantResolver;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.common.exception.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ,propagation=Propagation.REQUIRES_NEW)
public class MyAttendanceRequestService {
    private static final String MISSING="MISSING_ATTENDANCE",DEVICE="DEVICE_CHANGE",CREATE_DEVICE="attendance.create_device_change";
    private final AuthorizationService auth;
    private final WorkflowGrantResolver grants;
    private final EmployeeIdentityService business;
    private final MissingAttendanceQueryService missing;
    private final AttendanceDeviceChangeService devices;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private Access linked(String username) {
        var actor=auth.access(username);if(actor.employeeId()==null)throw AuthorizationService.denied();return actor;
    }
    public RequestList list(LocalDate from,LocalDate to,String type,String status,String approvalStatus,int page,int size,String username) {
        ScheduleGenerationService.validateRange(from,to);
        if(page<0||size<1||size>100||!Set.of("ALL",MISSING,DEVICE).contains(type)
                || status!=null&&!Set.of("DRAFT","PENDING","APPROVED","REJECTED","CANCELLED","COMPLETED").contains(status)
                || approvalStatus!=null&&!Set.of("DRAFT","PENDING","APPROVED","REJECTED","CANCELLED").contains(approvalStatus))
            throw new BusinessRuleException("Bộ lọc hoặc phân trang đơn không hợp lệ.");
        var actor=linked(username);
        var available=new ArrayList<String>();
        if(can(actor,AttendanceReadService.VIEW,AttendanceReadService.PROTECTED,actor.date(),false))available.add(MISSING);
        if(can(actor,CREATE_DEVICE,"attendance.create_device_change_protected",actor.date(),true))available.add(DEVICE);
        if(available.isEmpty()||!"ALL".equals(type)&&!available.contains(type))throw AuthorizationService.denied();
        var zone=ZoneId.of(business.businessDateContext(clock).timezone());
        var rows=jdbc.query("""
                select w.id,w.request_type,w.requester_id,w.created_at,w.submitted_at,w.status,w.version,
                       s.work_date,s.slot,m.event_type,m.intake_source,coalesce(r.business_date,s.work_date) resource_date,
                       exists(select from attendance_logs l where l.missing_request_id=w.id)
                         or exists(select from attendance_device_change_applications a where a.request_id=w.id) applied,
                       coalesce(p.state='FINALIZED',false) period_finalized
                from workflow_requests w
                left join missing_attendance_requests m on m.request_id=w.id
                left join scheduled_shifts s on s.id=m.scheduled_shift_id
                left join attendance_device_change_receipts r on r.request_id=w.id
                left join missing_attendance_schedule_sources pin on pin.request_id=m.request_id
                left join schedule_source_corrections c on c.id=pin.source_correction_id
                left join attendance_cycle_schedules cs on w.status='APPROVED'
                  and cs.schedule_id=coalesce(c.schedule_id,s.schedule_id) and cs.effective_period @> s.work_date
                left join attendance_periods p on p.cycle_id=cs.cycle_id and p.period_span @> s.work_date
                where w.target_employee_id=? and w.created_at>=? and w.created_at<?
                  and ((w.request_type='MISSING_ATTENDANCE' and m.request_id is not null)
                    or (w.request_type='DEVICE_CHANGE' and r.request_id is not null and w.requester_id=?))
                order by w.created_at desc,w.id desc
                """,(rs,n)->new Row(rs.getLong(1),rs.getString(2),rs.getLong(3),rs.getTimestamp(4).toInstant(),
                        rs.getTimestamp(5)==null?null:rs.getTimestamp(5).toInstant(),rs.getString(6),rs.getLong(7),
                        rs.getObject(8,LocalDate.class),rs.getString(9),rs.getString(10),rs.getString(11),
                        rs.getObject(12,LocalDate.class),rs.getBoolean("applied"),rs.getBoolean("period_finalized")),actor.employeeId(),
                Timestamp.from(from.atStartOfDay(zone).toInstant()),Timestamp.from(to.atStartOfDay(zone).toInstant()),actor.accountId());
        var cache=new HashMap<String,Boolean>();
        var visible=new ArrayList<RequestSummary>();
        for(var row:rows) {
            if(!available.contains(row.type())||!"ALL".equals(type)&&!type.equals(row.type())
                    ||status!=null&&!status.equals(row.status())||approvalStatus!=null&&!approvalStatus.equals(row.approvalStatus()))continue;
            boolean device=DEVICE.equals(row.type());
            String permission=device?CREATE_DEVICE:AttendanceReadService.VIEW;
            String protectedPermission=device?"attendance.create_device_change_protected":AttendanceReadService.PROTECTED;
            if(!cache.computeIfAbsent(row.type()+row.resourceDate(),k->can(actor,permission,protectedPermission,row.resourceDate(),device)))continue;
            boolean own=row.requester()==actor.accountId();
            boolean withdraw=!device&&own&&"SELF_SERVICE".equals(row.intakeSource())&&"PENDING".equals(row.status())
                    &&can(actor,MissingAttendanceService.CREATE,null,row.resourceDate(),true);
            visible.add(new RequestSummary(row.id(),row.type(),row.workDate(),row.slot(),row.event(),row.created(),row.submitted(),
                    row.status(),row.version(),row.applied(),withdraw,device&&own&&"DRAFT".equals(row.status()),
                    device&&own&&Set.of("DRAFT","PENDING").contains(row.status()),row.approvalStatus(),row.applicationStatus()));
        }
        // Authorization and filtering precede both count and pagination, across both request sources.
        int first=(int)Math.min((long)page*size,visible.size()),last=Math.min(first+size,visible.size());
        return new RequestList(from,to,zone.getId(),List.copyOf(available),new Page<>(page,size,visible.size(),List.copyOf(visible.subList(first,last))));
    }
    private record Row(long id,String type,long requester,Instant created,Instant submitted,String status,long version,
                       LocalDate workDate,String slot,String event,String intakeSource,LocalDate resourceDate,
                       boolean applied,boolean periodFinalized) {
        String approvalStatus() {
            return "COMPLETED".equals(status) ? "APPROVED" : status;
        }
        ApplicationStatus applicationStatus() {
            if(applied) return ApplicationStatus.APPLIED;
            if(periodFinalized) return ApplicationStatus.AWAITING_REOPEN;
            return "APPROVED".equals(approvalStatus()) ? ApplicationStatus.PENDING_APPLICATION : ApplicationStatus.NOT_APPLIED;
        }
    }
    private boolean can(Access actor,String permission,String protectedPermission,LocalDate date,boolean selfOnly) {
        if(date==null||selfOnly&&!auth.canSelf(actor,permission,actor.employeeId()))return false;
        try {
            var checks=List.of(auth.employeeAccess(actor,actor.employeeId(),actor.date()),auth.employeeAccess(actor,actor.employeeId(),date));
            grants.proof(actor,permission,checks);
            var sensitive=checks.stream().filter(AuthorizationService.EmployeeAccess::protectedTarget).toList();
            if(!sensitive.isEmpty()) {if(protectedPermission==null)return false;grants.proof(actor,protectedPermission,sensitive);}
            return true;
        } catch(AccessDeniedException denied) {return false;}
    }
    public MissingAttendanceDtos.Detail missingDetail(long id,String username) {
        return missing.detail(linked(username).employeeId(),id,username);
    }
    public MissingAttendanceDtos.History missingHistory(long id,String username) {
        return missing.history(linked(username).employeeId(),id,username);
    }
    public DeviceDetail deviceDetail(long id,String username) {
        var actor=linked(username);
        boolean own=Boolean.TRUE.equals(jdbc.queryForObject("select exists(select from workflow_requests where id=? and requester_id=? and target_employee_id=? and request_type='DEVICE_CHANGE')",
                Boolean.class,id,actor.accountId(),actor.employeeId()));
        if(!own)throw new ResourceNotFoundException("Không tìm thấy đơn đổi thiết bị của bạn.");
        var request=devices.detail(id,username); // Retain M04 resource-date/SELF/protected authority and receipt validation.
        var header=jdbc.queryForMap("select created_at,reason from workflow_requests where id=?",id);
        var decision=jdbc.query("select decision,decided_at,actor_id,reason from approval_decisions where request_id=?",
                (rs,n)->new Decision(rs.getString(1),rs.getTimestamp(2).toInstant(),rs.getLong(3),rs.getString(4)),id).stream().findFirst().orElse(null);
        var applied=jdbc.queryForList("select applied_at from attendance_device_change_applications where request_id=?",Timestamp.class,id)
                .stream().findFirst().map(Timestamp::toInstant).orElse(null);
        var events=jdbc.query("""
                select action,occurred_at,actor_id,reason from audit_logs where entity_type='DeviceChangeRequest' and entity_id=?
                and action in ('DEVICE_CHANGE_DRAFT','DEVICE_CHANGE_SUBMIT','DEVICE_CHANGE_CANCEL','DEVICE_CHANGE_APPROVE','DEVICE_CHANGE_REJECT') order by id
                """,(rs,n)->new Event(rs.getString(1),rs.getObject(2,LocalDateTime.class).toInstant(ZoneOffset.UTC),rs.getLong(3),rs.getString(4)),id);
        return new DeviceDetail(request,((Timestamp)header.get("created_at")).toInstant(),(String)header.get("reason"),decision,applied,events);
    }
}
