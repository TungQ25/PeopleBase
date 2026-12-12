package com.peoplebase.api.overtime.service;

import com.peoplebase.api.attendance.service.ScheduleAssignmentEmployeeLock;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import com.peoplebase.api.overtime.service.OvertimeEvidence.*;
import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
public class OvertimeCalculationService {
    private final JdbcTemplate jdbc;
    private final OvertimeRequestService requests;
    private final OvertimeApprovalAuthority authority;
    private final UserAccountRepository accounts;
    private final AuthorizationService auth;
    private final ScheduleAssignmentEmployeeLock employeeLock;
    private final EntityManager em;
    private final Clock clock;

    public record Result(long calculationId, long detailId, long attendanceRunId, Instant start, Instant end,
                         String exceptionCode, Long issueId) {}
    private record Detail(LocalDate date, Instant start, Instant end, long schedule, boolean confirmed) {}

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Result calculate(long employee,long request,long detail,String username) {
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var initial = auth.access(username);
        accounts.lockById(initial.accountId()).orElseThrow(AuthorizationService::denied);
        employeeLock.lock(employee);
        var header = requests.header(request,employee);
        var d = jdbc.query("""
                select work_date,lower(approved_span),upper(approved_span),schedule_id,current_confirmation_no is not null
                from overtime_request_details where id=? and request_id=? and employee_id=? for update
                """,(r,n) -> new Detail(r.getObject(1,LocalDate.class),r.getTimestamp(2)==null ?
                null : r.getTimestamp(2).toInstant(),r.getTimestamp(3)==null ? null : r.getTimestamp(3).toInstant(),
                r.getLong(4),r.getBoolean(5)),detail,request,employee).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chi tiết OT."));
        var actor = auth.access(username);
        if (!actor.accountId().equals(initial.accountId())) throw AuthorizationService.denied();
        var proof = authority.calculate(actor,employee,d.date());
        if (!"APPROVED".equals(header.status()) || d.end()==null || clock.instant().isBefore(d.end()) || d.confirmed())
            throw new ConflictException("Chỉ tính OT đã duyệt, đã kết thúc và chưa xác nhận.");
        var periods = jdbc.queryForList("""
                select p.state from attendance_periods p join attendance_cycle_schedules s on s.cycle_id=p.cycle_id
                where s.schedule_id=? and s.effective_period @> cast(? as date) and p.period_span @> cast(? as date)
                for share of p,s
                """,String.class,d.schedule(),d.date(),d.date());
        if (periods.contains("FINALIZED")) throw new ConflictException("Kỳ công đã khóa.");
        if (!jdbc.queryForObject("select to_regclass('current_attendance_calculations') is not null",Boolean.class))
            throw unavailable();
        long run = current(detail);
        var previous = find(detail,run);
        if (previous.isPresent()) return previous.get();
        var events = jdbc.query("""
                select log_id,log_revision_id,event_type,event_at,status from attendance_calculation_matches
                where run_id=? and not voided and not excluded and status<>'OUT_OF_DAY' order by event_at,log_id
                """,(r,n) -> new Event(r.getLong(1),r.getObject(2,Long.class),r.getString(3),
                r.getTimestamp(4).toInstant(),r.getString(5)),run);
        var c = OvertimeEvidence.calculate(d.start(),d.end(),events);
        long user = actor.accountId();
        Long in = null, out = null, issue = null;
        if (c.start()!=null) {
            in = match(detail,user,c.in(),c);
            out = match(detail,user,c.out(),c);
        }
        if (c.exception()!=null) {
            issue = jdbc.queryForObject("""
                    insert into overtime_issues(detail_id,employee_id,code,blocking,details,created_by_id)
                    values (?,?,'CONFIRMATION_EXCEPTION',true,?,?) returning id
                    """,Long.class,detail,employee,c.exception(),user);
            jdbc.update("""
                    update overtime_request_details set confirmation_status='CONFIRMATION_EXCEPTION'
                    where id=? and confirmation_status='PENDING_CONFIRMATION'
                    """,detail);
        }
        jdbc.update("""
                insert into overtime_calculations(detail_id,employee_id,attendance_run_id,in_match_id,out_match_id,
                    calculated_span,exception_code,issue_id,actor_id)
                values (?,?,?,?,?,case when cast(? as bigint) is not null then tstzrange(?,?,'[)') end,?,?,?)
                """,detail,employee,run,in,out,in,in==null?null:Timestamp.from(c.start()),
                out==null?null:Timestamp.from(c.end()),c.exception(),issue,user);
        var result = find(detail,run).orElseThrow();
        var fresh = auth.access(username);
        if (!fresh.accountId().equals(user) || !proof.equals(authority.calculate(fresh,employee,d.date())))
            throw AuthorizationService.denied();
        if (current(detail)!=run) throw unavailable();
        var log = new AuditLog();
        log.setActor(accounts.getReferenceById(user));
        log.setActorUsername(username);
        log.setEntityType("OvertimeCalculation");
        log.setEntityId(result.calculationId());
        log.setAction("OVERTIME_CALCULATE");
        log.setReason("Attendance BASE " + run);
        log.setOccurredAt(LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC));
        log.setAfterData(new AuditData(1,Map.of("detailId",Long.toString(detail),"attendanceRunId",Long.toString(run),
                "issueId",Objects.toString(issue,""))));
        em.persist(log);
        em.flush();
        return result;
    }

    private ConflictException unavailable() {
        return new ConflictException("Cần kết quả chấm công BASE hiện hành khớp nguồn lịch OT.");
    }

    private long current(long detail) {
        var ids = jdbc.queryForList("""
                select r.id from current_attendance_calculations r join overtime_request_details d
                on r.employee_id=d.employee_id and r.work_date=d.work_date and r.schedule_id=d.schedule_id
                and r.schedule_assignment_id=d.schedule_assignment_id and r.organization_settings_id=d.settings_id
                and r.business_timezone=d.business_timezone where d.id=?
                """,Long.class,detail);
        if (ids.size()!=1) throw unavailable();
        return ids.getFirst();
    }

    private Optional<Result> find(long detail,long run) {
        return jdbc.query("""
                select id,lower(calculated_span),upper(calculated_span),exception_code,issue_id
                from overtime_calculations where detail_id=? and attendance_run_id=?
                """,(r,n) -> new Result(r.getLong(1),detail,run,r.getTimestamp(2)==null?null:r.getTimestamp(2).toInstant(),
                r.getTimestamp(3)==null?null:r.getTimestamp(3).toInstant(),r.getString(4),r.getObject(5,Long.class)),
                detail,run).stream().findFirst();
    }

    private long match(long detail,long actor,Event event,Calculation c) {
        return jdbc.queryForObject("""
                insert into attendance_log_matches(log_id,log_revision_id,employee_id,event_type,event_at,match_revision,
                    match_status,actor_id,overtime_detail_id,overtime_work_date,overtime_covered_period)
                select ?,?,employee_id,?,?,(select coalesce(max(match_revision),0)+1 from attendance_log_matches where log_id=?),
                    'MATCHED_TO_OVERTIME',?,id,work_date,tstzrange(?,?,'[)')
                from overtime_request_details where id=? returning id
                """,Long.class,event.log(),event.revision(),event.type(),Timestamp.from(event.at()),event.log(),actor,
                Timestamp.from(c.start()),Timestamp.from(c.end()),detail);
    }
}
