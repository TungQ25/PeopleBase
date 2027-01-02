package com.peoplebase.api.overtime.service;

import com.peoplebase.api.attendance.service.ScheduleAssignmentEmployeeLock;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.overtime.dto.OvertimeCompensationDtos.*;
import com.peoplebase.api.overtime.enums.OvertimeCompensationType;
import com.peoplebase.api.overtime.service.OvertimeRequestService.Stored;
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

import static com.peoplebase.api.overtime.dto.OvertimeCompensationDtos.Operation.*;

@Service
@Validated
@RequiredArgsConstructor
@Transactional(isolation=Isolation.READ_COMMITTED)
public class OvertimeCompensationService {
    private final com.peoplebase.api.performance.service.KPIEvidenceReferenceSql kpiReferences;
    private final JdbcTemplate jdbc;
    private final OvertimeRequestService requests;
    private final OvertimeRequestSources sources;
    private final OvertimeApprovalAuthority authority;
    private final UserAccountRepository accounts;
    private final AuthorizationService auth;
    private final ScheduleAssignmentEmployeeLock employeeLock;
    private final EmployeeIdentityService calendar;
    private final EntityManager em;
    private final ObjectMapper json;
    private final Clock clock;

    private List<LocalDate> dates(List<Stored> rows) {
        return rows.stream().map(row -> row.source().detail().workDate()).distinct().sorted().toList();
    }

    public Result read(long employee,long request,String username) {
        var actor = auth.access(username);
        var header = requests.header(request,employee);
        authority.compensation(actor,employee,header,dates(requests.read(request)),"overtime.view");
        return result(request);
    }

    private Result result(long request) {
        return new Result(request,jdbc.query("""
                select b.*,not overtime_live_calculation(b.calculation_id) as stale,
                    (case when v.outcome_status='CONFIRMED_NO_OVERTIME' or b.compensation_outcome='PAID'
                      then 0 else b.credit_seconds end)-overtime_credit_net(b.detail_id) as delta
                from overtime_benefit_sources b join overtime_confirmation_versions v on v.id=b.confirmation_id
                where b.request_id=? order by b.detail_id
                """,(r,n) -> new Benefit(r.getLong("detail_id"),r.getLong("confirmation_id"),r.getInt("version_no"),
                OvertimeCompensationType.valueOf(r.getString("compensation_outcome")),r.getBigDecimal("confirmed_seconds"),
                r.getLong("window_id"),r.getBigDecimal("paid_multiplier"),r.getObject("compensatory_policy_id",Long.class),
                r.getBigDecimal("credit_seconds"),r.getBigDecimal("delta"),r.getObject("posting_id",Long.class),
                r.getObject("reversal_id",Long.class),r.getBoolean("blocked") || r.getBoolean("stale")),request));
    }

    public Result act(long employee,long request,@Valid @NotNull Command input,String username) {
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var initial = auth.access(username);
        accounts.lockById(initial.accountId()).orElseThrow(AuthorizationService::denied);
        employeeLock.lock(employee);
        var header = requests.header(request,employee);
        var rows = requests.read(request);
        var dates = dates(rows);
        var actor = auth.access(username);
        long user = actor.accountId();
        if (!initial.accountId().equals(user)) throw AuthorizationService.denied();
        String permission = switch(input.operation()) {
            case ACKNOWLEDGE_LIMIT -> "overtime.resolve_exception";
            case CORRECT_TYPE -> "overtime.correct_compensation";
            default -> "overtime.post_paid";
        };
        var proof = authority.compensation(actor,employee,header,dates,permission);
        var payload = json.writeValueAsString(input);
        var previous = jdbc.query("""
                select result,actor_id=? and request_id=? and payload=cast(? as jsonb)
                from overtime_compensation_commands where request_key=?
                """,(r,n) -> {
            if (!r.getBoolean(2)) throw new ConflictException("Mã lệnh đã được sử dụng.");
            return json.readValue(r.getString(1),Result.class);
        },user,request,payload,input.requestKey());
        if (!previous.isEmpty()) return previous.getFirst();
        boolean correction = input.operation()==CORRECT_TYPE;
        if (correction!=(input.targetType()!=null) || (input.operation()==ACKNOWLEDGE_LIMIT)!=(input.issueId()!=null)
                || !correction && input.confirmationIds().size()!=1)
            throw new BusinessRuleException("Dữ liệu không phù hợp với thao tác quyền lợi OT.");
        if (!Set.of("APPROVED","COMPLETED").contains(header.status())) throw conflict();
        jdbc.queryForList("select id from overtime_request_details where request_id=? order by id for update",Long.class,request);
        var current = result(request).benefits().stream().filter(b -> input.confirmationIds().contains(b.confirmationId())).toList();
        if (current.size()!=input.confirmationIds().size()) throw conflict();
        var now = calendar.lockBusinessDate(clock);
        var first = current.getFirst();
        switch(input.operation()) {
            case POST_PAID, REVERSE_PAID -> post(first,input,user);
            case ACKNOWLEDGE_LIMIT -> {
                writable(first);
                if (jdbc.update("""
                        update overtime_issues set resolved_by_id=?,resolved_at=clock_timestamp(),resolution_reason=?
                        where id=? and detail_id=? and code='POLICY_LIMIT' and resolved_at is null
                        """,user,input.reason().trim(),input.issueId(),first.detailId())!=1) throw conflict();
            }
            case CORRECT_TYPE -> {
                if (!"APPROVED".equals(header.status()) || current.size()!=rows.size()) throw conflict();
                var resolved = sources.reviewCompensation(employee,request,input.targetType(),
                        rows.stream().map(r -> r.source().detail()).toList(),now);
                if (resolved.policy().id()!=header.policy()) throw conflict();
                for (int i=0;i<rows.size();i++) {
                    var row = rows.get(i);
                    var source = resolved.lines().get(i);
                    var b = current.stream().filter(x -> x.detailId()==row.id()).findFirst().orElseThrow();
                    if (source.assignment()!=row.source().assignment() || source.schedule()!=row.source().schedule()
                            || source.settings()!=row.source().settings() || source.context()!=row.source().context()
                            || !Objects.equals(source.holiday(),row.source().holiday()) || b.type()==input.targetType()
                            || b.blocked() || b.type()==com.peoplebase.api.overtime.enums.OvertimeCompensationType.PAID
                                && b.postingId()!=null && b.reversalId()==null) throw conflict();
                    writable(b);
                    correct(b,input,user,source.window(),now.checkedAt());
                }
            }
        }
        var fresh = auth.access(username);
        if (!fresh.accountId().equals(user) || !authority.compensation(fresh,employee,header,dates,permission).equals(proof))
            throw AuthorizationService.denied();
        var result = result(request);
        jdbc.update("""
                insert into overtime_compensation_commands(request_key,request_id,actor_id,payload,result)
                values (?,?,?,cast(? as jsonb),cast(? as jsonb))
                """,input.requestKey(),request,user,payload,json.writeValueAsString(result));
        var log = new AuditLog();
        log.setActor(accounts.getReferenceById(user));
        log.setActorUsername(username);
        log.setEntityType("OvertimeRequest");
        log.setEntityId(request);
        log.setAction("OVERTIME_"+input.operation());
        log.setReason(input.reason().trim());
        log.setOccurredAt(LocalDateTime.ofInstant(now.checkedAt(),ZoneOffset.UTC));
        log.setBeforeData(new AuditData(1,Map.of("confirmationIds",input.confirmationIds().toString())));
        log.setAfterData(new AuditData(1,Map.of("requestKey",input.requestKey().toString(),
                "confirmationIds",result.benefits().stream().map(Benefit::confirmationId).toList().toString())));
        em.persist(log);
        em.flush();
        return result;
    }

    private ConflictException conflict() {
        return new ConflictException("Nguồn OT chưa ổn định, sai phiên bản hoặc cần đối soát quyền lợi.");
    }

    private void writable(Benefit b) {
        if (jdbc.queryForList("""
                select p.id from attendance_periods p join overtime_confirmation_versions v on v.period_id=p.id
                where v.id=? and p.state<>'FINALIZED' for share of p
                """,Long.class,b.confirmationId()).size()!=1) throw conflict();
    }

    private void post(Benefit b,Command input,long user) {
        boolean reverse = input.operation()==REVERSE_PAID;
        if (!reverse && jdbc.queryForObject("select overtime_credit_net(?)<>0",Boolean.class,b.detailId()))
            throw new ConflictException("Cần HR đối soát hết quyền lợi nghỉ bù trước khi ghi OT trả tiền.");
        if (b.type()!=OvertimeCompensationType.PAID || b.confirmedSeconds().signum()<=0
                || b.reversalId()!=null || reverse!=(b.postingId()!=null) || !reverse && b.blocked()) throw conflict();
        if (reverse && jdbc.queryForObject("select exists(select from payroll_source_references where ot_posting_id=?)",
                Boolean.class,b.postingId())) throw conflict();
        jdbc.update("""
                insert into overtime_postings(confirmation_id,detail_id,employee_id,window_id,compensation_type,
                    confirmed_seconds,posting_kind,reverses_posting_id,actor_id,posted_at,reason,idempotency_key)
                select id,detail_id,employee_id,window_id,compensation_outcome,confirmed_seconds,?,?,?,
                    clock_timestamp(),?,? from overtime_confirmation_versions where id=?
                """,reverse?"REVERSAL":"GRANT",b.postingId(),user,input.reason().trim(),
                "ot-paid:"+input.requestKey(),b.confirmationId());
    }

    private void correct(Benefit b,Command input,long user,long window,Instant time) {
        if (jdbc.queryForObject("""
                select exists(select from payroll_source_references where ot_confirmation_id=?)
                    or %s
                """.formatted(kpiReferences.overtime("?")),Boolean.class,b.confirmationId(),b.confirmationId())) throw conflict();
        var at = Timestamp.from(time);
        var reason = input.reason().trim();
        jdbc.update("""
                insert into overtime_unconfirmation_events(detail_id,confirmation_no,actor_id,occurred_at,reason)
                values (?,?,?,?,?)
                """,b.detailId(),b.version(),user,at,reason);
        jdbc.update("""
                update overtime_request_details set current_confirmation_no=null,current_actual_period=null,
                    confirmation_status='PENDING_CONFIRMATION' where id=?
                """,b.detailId());
        jdbc.update("""
                insert into overtime_confirmation_versions(detail_id,version_no,employee_id,work_date,schedule_id,
                    window_id,compensation_outcome,day_context,approved_period,period_id,cycle_id,cycle_schedule_id,
                    outcome_status,effective_in_match_id,effective_out_match_id,calculated_period,confirmed_start,
                    confirmed_end,confirmed_by_id,confirmed_at,reason,adjustment_asset_id,calculation_id,correction_key)
                select detail_id,version_no+1,employee_id,work_date,schedule_id,?,?,day_context,approved_period,
                    period_id,cycle_id,cycle_schedule_id,outcome_status,effective_in_match_id,effective_out_match_id,
                    calculated_period,confirmed_start,confirmed_end,?,?,?,adjustment_asset_id,calculation_id,?
                from overtime_confirmation_versions where id=?
                """,window,input.targetType().name(),user,at,reason,input.requestKey(),b.confirmationId());
        jdbc.update("""
                update overtime_request_details d set current_confirmation_no=v.version_no,last_confirmation_no=v.version_no,
                    current_actual_period=v.confirmed_period,confirmation_status=v.outcome_status
                from overtime_confirmation_versions v where v.detail_id=d.id and d.id=? and v.version_no=?
                """,b.detailId(),b.version()+1);
    }
}
