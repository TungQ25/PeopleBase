package com.peoplebase.api.overtime.service;

import com.peoplebase.api.attendance.service.ScheduleAssignmentEmployeeLock;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos.*;
import com.peoplebase.api.overtime.repository.OvertimePolicyStore;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;
import tools.jackson.databind.ObjectMapper;

import static com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos.Operation.*;

@Service
@Validated
@RequiredArgsConstructor
public class OvertimeConfirmationService {
    private final com.peoplebase.api.performance.service.KPIEvidenceReferenceSql kpiReferences;
    private final JdbcTemplate jdbc;
    private final OvertimeRequestService requests;
    private final OvertimeCalculationService calculations;
    private final OvertimeRequestSources sources;
    private final OvertimeApprovalAuthority authority;
    private final UserAccountRepository accounts;
    private final AuthorizationService auth;
    private final ScheduleAssignmentEmployeeLock employeeLock;
    private final OvertimePolicyStore store;
    private final EntityManager em;
    private final ObjectMapper json;
    private final Clock clock;

    private record Detail(long id, LocalDate date, ZoneId zone, int last, Integer current, Instant deadline) {}
    private record Source(long run, Instant start, Instant end) {}
    private record Period(long id, long cycle, long schedule) {}

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Result act(long employee,long request,long detail,@Valid @NotNull Command input,String username) {
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var initial = auth.access(username);
        accounts.lockById(initial.accountId()).orElseThrow(AuthorizationService::denied);
        employeeLock.lock(employee);
        var header = requests.header(request,employee);
        var d = jdbc.query("""
                select d.work_date,d.business_timezone,d.last_confirmation_no,d.current_confirmation_no,v.deadline
                from overtime_request_details d left join overtime_confirmation_deadlines v on v.detail_id=d.id
                where d.id=? and d.request_id=? for update of d
                """,(r,n) -> new Detail(detail,r.getObject(1,LocalDate.class),ZoneId.of(r.getString(2)),r.getInt(3),
                r.getObject(4,Integer.class),r.getTimestamp(5)==null?null:r.getTimestamp(5).toInstant()),detail,request)
                .stream().findFirst().orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chi tiết OT."));
        var actor = auth.access(username);
        long user = actor.accountId();
        if (!initial.accountId().equals(user)) throw AuthorizationService.denied();
        boolean reopen = input.operation()==UNCONFIRM;
        var proof = authority.confirm(actor,employee,header,d.date(),reopen);
        var payload = json.writeValueAsString(input);
        var previous = jdbc.query("""
                select result,actor_id=? and detail_id=? and payload=cast(? as jsonb)
                from overtime_confirmation_commands where request_key=?
                """,(r,n) -> {
            if (!r.getBoolean(2)) throw new ConflictException("Mã lệnh đã được sử dụng.");
            return json.readValue(r.getString(1),Result.class);
        },user,detail,payload,input.requestKey());
        if (!previous.isEmpty()) return previous.getFirst();
        if (d.deadline()==null || d.last()!=input.expectedVersion() || reopen!=(d.current()!=null))
            throw new ConflictException("Trạng thái hoặc phiên bản xác nhận OT đã thay đổi.");
        if (input.operation()==CONFIRM) sources.requireWorkedDay(employee,d.date());
        if (input.operation()!=CONFIRM && (input.start()!=null || input.end()!=null || reopen && input.evidenceAssetId()!=null))
            throw new BusinessRuleException("Dữ liệu không phù hợp với thao tác xác nhận.");
        var periods = jdbc.query("""
                select p.id,p.cycle_id,s.id from attendance_periods p
                join attendance_cycle_schedules s on s.cycle_id=p.cycle_id
                join overtime_request_details d on d.schedule_id=s.schedule_id and s.effective_period @> d.work_date
                where d.id=? and p.period_span @> d.work_date and p.state<>'FINALIZED' for share of p,s
                """,(r,n) -> new Period(r.getLong(1),r.getLong(2),r.getLong(3)),detail);
        if (periods.size()!=1) throw new ConflictException("Cần một kỳ công phù hợp chưa chốt.");
        var now = clock.instant();
        var result = reopen ? reopen(d,input,user,now) : confirm(d,input,user,now,periods.getFirst());
        var fresh = auth.access(username);
        if (!fresh.accountId().equals(user) || !authority.confirm(fresh,employee,header,d.date(),reopen).equals(proof))
            throw AuthorizationService.denied();
        jdbc.update("""
                insert into overtime_confirmation_commands(request_key,detail_id,version_no,actor_id,operation,payload,result)
                values (?,?,?,?,?,cast(? as jsonb),cast(? as jsonb))
                """,input.requestKey(),detail,result.version(),user,input.operation().name(),payload,json.writeValueAsString(result));
        var log = new AuditLog();
        log.setActor(accounts.getReferenceById(user));
        log.setActorUsername(username);
        log.setEntityType("OvertimeDetail");
        log.setEntityId(detail);
        log.setAction("OVERTIME_"+input.operation());
        log.setReason(input.reason().trim());
        log.setOccurredAt(LocalDateTime.ofInstant(now,ZoneOffset.UTC));
        log.setBeforeData(new AuditData(1,Map.of("current",Objects.toString(d.current(),""))));
        log.setAfterData(new AuditData(1,Map.of("status",result.status(),"version",Integer.toString(result.version()),
                "overdue",Boolean.toString(result.overdue()),"requestKey",input.requestKey().toString(),
                "calculationId",input.calculationId().toString(),"limitIssueId",Objects.toString(result.limitIssueId(),""))));
        em.persist(log);
        em.flush();
        return result;
    }

    boolean canReopenSource(long detail,int current,long calculation) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from overtime_confirmation_versions v
                where v.detail_id=? and v.version_no=? and v.calculation_id=?
                and not exists(select from overtime_postings p where p.confirmation_id=v.id and p.posting_kind='GRANT' and p.compensation_type='PAID'
                    and not exists(select from overtime_postings r where r.reverses_posting_id=p.id))
                and not exists(select from payroll_source_references where ot_confirmation_id=v.id)
                and not %s)
                """.formatted(kpiReferences.overtime("v.id")),Boolean.class,detail,current,calculation));
    }

    private Result reopen(Detail d,Command input,long user,Instant now) {
        if (!canReopenSource(d.id(),d.current(),input.calculationId()))
            throw new ConflictException("Sai nguồn xác nhận hoặc cần đối soát dữ liệu liên quan trước khi mở lại.");
        jdbc.update("""
                insert into overtime_unconfirmation_events(detail_id,confirmation_no,actor_id,occurred_at,reason)
                values (?,?,?,?,?)
                """,d.id(),d.current(),user,Timestamp.from(now),input.reason().trim());
        boolean late = !now.isBefore(d.deadline());
        String status = late ? "OVERDUE_CONFIRMATION" : "PENDING_CONFIRMATION";
        jdbc.update("""
                update overtime_request_details set current_confirmation_no=null,current_actual_period=null,
                    confirmation_status=? where id=?
                """,status,d.id());
        return new Result(d.id(),d.last(),status,late,null);
    }

    private Result confirm(Detail d,Command input,long user,Instant now,Period period) {
        var src = jdbc.query("""
                select attendance_run_id,lower(calculated_span),upper(calculated_span)
                from overtime_calculations where id=? and detail_id=?
                """,(r,n) -> new Source(r.getLong(1),r.getTimestamp(2)==null?null:r.getTimestamp(2).toInstant(),
                r.getTimestamp(3)==null?null:r.getTimestamp(3).toInstant()),input.calculationId(),d.id())
                .stream().findFirst().orElseThrow(() -> new ConflictException("Thiếu kết quả tính OT."));
        if (calculations.current(d.id())!=src.run()) throw new ConflictException("Cần tính lại OT.");
        boolean zero = input.operation()==CONFIRM_NO_OVERTIME;
        Instant start = zero ? null : input.start()==null ? src.start() : input.start();
        Instant end = zero ? null : input.end()==null ? src.end() : input.end();
        if ((input.start()==null)!=(input.end()==null)) throw new BusinessRuleException("Cần đủ hai mốc giờ.");
        if (!zero) validate(d,start,end,now);
        if ((!Objects.equals(start,src.start()) || !Objects.equals(end,src.end())) && input.evidenceAssetId()==null)
            throw new BusinessRuleException("Điều chỉnh giờ OT cần chứng từ.");
        if (input.evidenceAssetId()!=null) store.evidence(input.evidenceAssetId(),user,now);
        String status = zero ? "CONFIRMED_NO_OVERTIME" : "CONFIRMED";
        int version = d.last()+1;
        jdbc.update("""
                insert into overtime_confirmation_versions(detail_id,version_no,employee_id,work_date,schedule_id,
                    window_id,compensation_outcome,day_context,approved_period,period_id,cycle_id,cycle_schedule_id,
                    outcome_status,effective_in_match_id,effective_out_match_id,calculated_period,confirmed_start,
                    confirmed_end,confirmed_by_id,confirmed_at,reason,adjustment_asset_id,calculation_id)
                select d.id,?,d.employee_id,d.work_date,d.schedule_id,d.window_id,d.compensation_type,d.day_context,
                    d.approved_span,?,?,?,?,c.in_match_id,c.out_match_id,c.calculated_span,?,?,?,?,?,?,c.id
                from overtime_request_details d join overtime_calculations c on c.detail_id=d.id where c.id=?
                """,version,period.id(),period.cycle(),period.schedule(),status,zero?null:Timestamp.from(start),
                zero?null:Timestamp.from(end),user,Timestamp.from(now),input.reason().trim(),input.evidenceAssetId(),input.calculationId());
        jdbc.update("""
                update overtime_request_details d set current_confirmation_no=v.version_no,last_confirmation_no=v.version_no,
                    current_actual_period=v.confirmed_period,confirmation_status=v.outcome_status
                from overtime_confirmation_versions v where v.detail_id=d.id and d.id=? and v.version_no=?
                """,d.id(),version);
        jdbc.update("""
                update overtime_issues i set resolved_at=clock_timestamp(),resolved_by_id=?,resolution_reason=?
                where detail_id=? and resolved_at is null and (
                  (code='CONFIRMATION_EXCEPTION' and exists(select from overtime_calculations where issue_id=i.id))
                  or (code='OVERDUE_CONFIRMATION' and exists(select from overtime_deadline_events e where e.issue_id=i.id)))
                """,user,input.reason().trim(),d.id());
        Long issue = zero ? null : limitIssue(d.id(),user);
        return new Result(d.id(),version,status,!now.isBefore(d.deadline()),issue);
    }

    private void validate(Detail d,Instant start,Instant end,Instant now) {
        if (start==null || end==null || !start.isBefore(end) || end.isAfter(now)
                || start.getNano()%1000!=0 || end.getNano()%1000!=0
                || start.isBefore(d.date().atTime(6,0).atZone(d.zone()).toInstant())
                || end.isAfter(d.date().atTime(22,0).atZone(d.zone()).toInstant()))
            throw new BusinessRuleException("Giờ OT phải thuộc ngày đã duyệt trong khoảng 06:00–22:00 và đã kết thúc.");
        if (jdbc.queryForObject("""
                with candidate as (select employee_id,work_date,tstzrange(?,?,'[)') span
                    from overtime_request_details where id=?)
                select exists(select from candidate c join overtime_request_details o using(employee_id)
                    where o.id<>? and o.current_actual_period && c.span)
                or exists(select from candidate c join overtime_leave_intervals l using(employee_id)
                    where l.status='APPROVED' and l.leave_span && c.span)
                or exists(select from candidate c join scheduled_shifts s using(employee_id,work_date)
                    join shift_revisions r on r.id=s.shift_revision_id
                    where tstzrange((s.work_date+r.start_time) at time zone s.business_timezone,
                        (s.work_date+r.end_time) at time zone s.business_timezone,'[)') && c.span)
                """,Boolean.class,Timestamp.from(start),Timestamp.from(end),d.id(),d.id()))
            throw new ConflictException("Giờ thực tế trùng ca, nghỉ đã duyệt hoặc OT đã xác nhận.");
    }

    private Long limitIssue(long detail,long user) {
        return jdbc.query("""
                insert into overtime_issues(detail_id,employee_id,code,blocking,details,created_by_id)
                select d.id,d.employee_id,'POLICY_LIMIT',true,'Actual OT exceeds limit, version '||d.last_confirmation_no,?
                from overtime_request_details d join overtime_policies p on p.id=d.policy_id
                join overtime_confirmation_versions v on v.detail_id=d.id and v.version_no=d.current_confirmation_no
                join attendance_periods a on a.id=v.period_id
                cross join lateral (
                    select sum(x.confirmed_seconds) filter(where x.work_date=d.work_date) daily,
                        sum(x.confirmed_seconds) filter(where date_trunc('week',x.work_date)=date_trunc('week',d.work_date)) weekly,
                        sum(x.confirmed_seconds) filter(where date_trunc('month',x.work_date)=date_trunc('month',d.work_date)) monthly,
                        sum(x.confirmed_seconds) filter(where extract(year from x.work_date)=extract(year from d.work_date)) yearly,
                        sum(x.confirmed_seconds) filter(where a.period_span @> x.work_date) cycle
                    from overtime_request_details o join overtime_confirmation_versions x
                        on x.detail_id=o.id and x.version_no=o.current_confirmation_no where o.employee_id=d.employee_id
                ) totals
                where d.id=? and (daily>60.0*case d.day_context when 'HOLIDAY' then p.holiday_limit_minutes
                    when 'SCHEDULED_DAY_OFF' then p.scheduled_day_off_limit_minutes else p.normal_day_limit_minutes end
                    or weekly>60.0*p.week_limit_minutes or monthly>60.0*p.calendar_month_limit_minutes
                    or yearly>60.0*p.year_limit_minutes or cycle>60.0*p.attendance_cycle_limit_minutes)
                returning id
                """,(r,n) -> r.getLong(1),user,detail).stream().findFirst().orElse(null);
    }
}
