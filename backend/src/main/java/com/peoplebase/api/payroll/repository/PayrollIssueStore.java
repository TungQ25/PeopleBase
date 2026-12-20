package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.dto.PayrollIssueDtos.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.*;

@Repository
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
public class PayrollIssueStore {
    private final JdbcTemplate jdbc;
    public List<Issue> list(long period,Long id,Long before,int limit,State state,Gate gate) {
        return jdbc.query("""
                with candidates as (
                    select i.*, (i.run_id is null or r.status<>'SUPERSEDED') as active
                    from payroll_issues i left join payroll_runs r on r.id=i.run_id
                    where i.period_id=? and (?::bigint is null or i.id=?) and (?::bigint is null or i.id<?)
                        and (?::text is null or i.state=?)
                ), flags as (
                    select candidates.*,
                        active and state='OPEN' and blocking and stage='CALCULATION' as calculation_blocking,
                        active and state='OPEN' and blocking and stage in ('CALCULATION','APPROVAL') as approval_blocking,
                        active and state='OPEN' and stage='PAYMENT' as payment_blocking
                    from candidates
                )
                select id,run_id,employee_id,code,stage,origin,state,active,calculation_blocking,approval_blocking,
                    payment_blocking,details,source_reference_id,recorded_at,resolved_by_id,resolved_at
                from flags where case ?::text when 'CALCULATION' then calculation_blocking
                    when 'APPROVAL' then approval_blocking when 'PAYMENT' then payment_blocking else true end
                order by id desc limit ?
                """,(rs,n)->new Issue(rs.getLong(1),rs.getObject(2,Long.class),rs.getObject(3,Long.class),rs.getString(4),
                    rs.getString(5),rs.getString(6),rs.getString(7),rs.getBoolean(8),rs.getBoolean(9),rs.getBoolean(10),
                    rs.getBoolean(11),rs.getString(12),rs.getObject(13,Long.class),rs.getTimestamp(14).toInstant(),
                    rs.getObject(15,Long.class),rs.getTimestamp(16)==null?null:rs.getTimestamp(16).toInstant()),
                period,id,id,before,before,state==null?null:state.name(),state==null?null:state.name(),gate==null?null:gate.name(),limit);
    }
    public Issue issue(long period,long id,boolean lock) {
        if(lock && jdbc.queryForList("select id from payroll_issues where period_id=? and id=? for update",Long.class,period,id).isEmpty()) throw missing();
        return list(period,id,null,1,null,null).stream().findFirst().orElseThrow(PayrollIssueStore::missing);
    }
    public Source source(long period,Long reference,Long run) {
        return jdbc.query("""
                select s.id,s.version_no,r.source_kind from payroll_source_snapshots s
                left join payroll_source_references r on r.snapshot_id=s.id and r.period_id=s.period_id and r.id=?
                where s.period_id=? and case when ?::bigint is not null then r.id is not null
                    else exists(select from payroll_runs x where x.id=? and x.snapshot_id=s.id) end
                """,(rs,n)->new Source(rs.getLong(1),rs.getInt(2),rs.getString(3)),reference,period,reference,run)
                .stream().findFirst().orElse(null);
    }

    public boolean matchesSource(long period,long reference,Long employee,Long run) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from payroll_source_references r where r.id=? and r.period_id=?
                    and (?::bigint is null or r.employee_id=?)
                    and (?::bigint is null or exists(select from payroll_runs x where x.id=? and x.snapshot_id=r.snapshot_id)))
                """,Boolean.class,reference,period,employee,employee,run,run));
    }
    public List<Event> events(long issue) {
        return jdbc.query("select id,action,actor_id,occurred_at,reason,evidence_asset_id from payroll_issue_events where issue_id=? order by id",
                (rs,n)->new Event(rs.getLong(1),rs.getString(2),rs.getLong(3),rs.getTimestamp(4).toInstant(),rs.getString(5),rs.getObject(6,Long.class)),issue);
    }
    public long insert(long period,Long run,Long employee,Code code,String details,Long reference,long actor) {
        return jdbc.queryForObject("""
                insert into payroll_issues(period_id,run_id,employee_id,code,blocking,details,recorded_by_id,recorded_at,stage,origin,source_reference_id)
                values (?,?,?,?,?,?,?,clock_timestamp(),?,?,?) returning id
                """,Long.class,period,run,employee,code.name(),code.blocking,details,actor,code.stage,code.system?"SYSTEM":"MANUAL",reference);
    }
    public void event(long issue,String action,long actor,String reason,Long evidence) {
        jdbc.update("insert into payroll_issue_events(issue_id,action,actor_id,reason,evidence_asset_id) values (?,?,?,?,?)",issue,action,actor,reason,evidence);
    }
    public void resolve(long id,long actor,String reason,Long evidence,Long policy) {
        resolve(id,actor,reason,evidence,policy,null);
    }
    public void resolve(long id,long actor,String reason,Long evidence,Long policy,java.time.LocalDate businessDate) {
        if(jdbc.update("""
                update payroll_issues set resolved_by_id=?,resolved_at=clock_timestamp(),resolution_note=?,evidence_asset_id=?,
                    waived=?,waiver_policy_id=?,resolution_business_date=? where id=? and resolved_at is null
                """,actor,reason,evidence,policy!=null,policy,businessDate,id)!=1) throw new ConflictException("Vấn đề đã được xử lý.");
    }
    public long system(long period,Long run,Long employee,Code code,String details,long actor,String reason) {
        var existing=jdbc.queryForList("""
                select id from payroll_issues where period_id=? and run_id is not distinct from ?::bigint
                    and employee_id is not distinct from ?::bigint and code=? and origin='SYSTEM' and resolved_at is null
                """,Long.class,period,run,employee,code.name());
        if(!existing.isEmpty()) return existing.getFirst();
        long id=insert(period,run,employee,code,details,null,actor); event(id,"OPEN",actor,reason,null); return id;
    }
    public boolean blocks(long period,long run,String stage) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from payroll_issues i where i.period_id=? and (i.run_id is null or i.run_id=?)
                    and i.resolved_at is null and i.blocking and (i.stage='CALCULATION' or i.stage=?))
                """,Boolean.class,period,run,stage));
    }
    public long countApprovalBlockers(long period, long run) {
        return countApprovalBlockers(period,run,false);
    }
    public long countApprovalBlockers(long period,long run,boolean independentApprover) {
        return jdbc.queryForObject("""
                select count(*) from payroll_issues
                where period_id=? and (run_id is null or run_id=?) and resolved_at is null
                    and blocking and stage in ('CALCULATION','APPROVAL')
                    and (not ? or run_id is distinct from ?::bigint or origin<>'SYSTEM' or code<>'NO_ELIGIBLE_APPROVER')
                """, Long.class,period,run,independentApprover,run);
    }
    public void retryCalculation(long period,long actor,String reason) {
        for(long id:jdbc.queryForList("select id from payroll_issues where period_id=? and run_id is null and origin='SYSTEM' and code='CALCULATION_BLOCKED' and resolved_at is null for update",
                Long.class,period)) {
            resolve(id,actor,reason,null,null); event(id,"RESOLVE",actor,reason,null);
        }
    }
    public void eligibleApprover(long period,long run,long actor,String reason) {
        for(long id:jdbc.queryForList("""
                select id from payroll_issues where period_id=? and run_id=? and origin='SYSTEM'
                    and code='NO_ELIGIBLE_APPROVER' and resolved_at is null for update
                """,Long.class,period,run)) {
            resolve(id,actor,reason,null,null); event(id,"RESOLVE",actor,reason,null);
        }
    }
    public List<Policy> policies() {
        return jdbc.query("select id,version_no,lower(effective_period),upper(effective_period),decision_asset_id,approved_by_id,approved_at from payroll_issue_waiver_policies order by version_no desc",
                (rs,n)->new Policy(rs.getLong(1),rs.getInt(2),rs.getObject(3,java.time.LocalDate.class),rs.getObject(4,java.time.LocalDate.class),
                        rs.getLong(5),rs.getLong(6),rs.getTimestamp(7).toInstant()));
    }
    public Long waiverPolicy(java.time.LocalDate date) {
        return jdbc.queryForList("""
                select p.id from payroll_issue_waiver_policies p join document_assets a on a.id=p.decision_asset_id
                where p.effective_period @> ?::date and a.classification='PAYROLL_DECISION' and a.byte_size>0
                    and a.uploaded_by_id=p.approved_by_id and a.uploaded_at<=p.approved_at
                """,Long.class,date).stream().findFirst().orElse(null);
    }
    private static ResourceNotFoundException missing() { return new ResourceNotFoundException("Không tìm thấy vấn đề kỳ lương."); }
}
