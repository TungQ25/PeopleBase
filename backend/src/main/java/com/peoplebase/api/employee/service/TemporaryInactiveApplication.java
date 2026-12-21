package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.service.TemporaryInactiveWorkflow.Context;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static com.peoplebase.api.employee.service.TemporaryInactiveRouting.*;
import static com.peoplebase.api.employee.service.TemporaryInactiveWorkflow.*;

/** Only invoked inside the locked workflow command. One immutable start receipt per V4 request. */
@Component
@RequiredArgsConstructor
class TemporaryInactiveApplication {
    private final JdbcTemplate sql;
    private final TemporaryInactiveRouting routing;
    private final TemporaryInactiveChecks checks;
    private final ObjectMapper json;

    private String review(Context c,boolean complete,boolean started) {
        var e=c.entry();
        long employee=c.target().employee();
        if (!complete) return "APPROVAL_EVIDENCE";
        if (checks.exists("""
                select from workflow_issues i where i.request_id=? and i.state='OPEN' and i.blocking
                  and not exists(select from audit_logs l where l.entity_type='TemporaryInactive'
                   and l.entity_id=i.request_id and l.action='TEMPORARY_INACTIVE_BLOCKED'
                   and l.after_data#>>'{values,issue}'=i.id::text)
                """,c.id())) return "UNKNOWN_ISSUE";
        if (!started) {
            if (checks.hasEffect(c.id())) return "INVALID_SOURCE";
            String problem=checks.plan(employee,c.id(),e.startDate(),e.endDate(),c.day());
            return problem!=null?problem:checks.external(employee,e.startDate(),e.endDate(),false);
        }
        if (c.day().isAfter(e.endDate().plusDays(1))) return "RETURN_OVERDUE";
        LocalDate joined=sql.queryForObject("select actual_join_date from employees where id=?",LocalDate.class,employee);
        if (!TemporaryInactivePeriod.canResume(e.employee().employeeStatus(),joined,c.detail().lastWorkingDate(),
                e.startDate(),e.endDate(),c.day()) || e.actualEndDate()!=null
                || !checks.exists("""
                    select from employee_status_periods s join workflow_applications x on x.request_id=s.source_request_id
                    join workflow_requests w on w.id=x.request_id and w.application_key=x.application_key
                    where s.employee_id=? and s.status='TEMPORARILY_INACTIVE' and s.source_request_id=?
                      and s.effective_from=x.business_date and s.effective_to=?
                      and not exists(select from employee_status_periods n where n.employee_id=s.employee_id
                        and n.effective_from>s.effective_from)
                    """,employee,c.id(),e.endDate().plusDays(1))) return "INVALID_SOURCE";
        return checks.external(employee,c.day(),c.day().isAfter(e.endDate())?c.day():e.endDate(),true);
    }

    private boolean permanent(Context c,String problem) {
        return "DATE_PASSED".equals(problem) || ("NOT_ELIGIBLE".equals(problem)
                && c.entry().employee().employeeStatus()==EmployeeStatus.RESIGNED);
    }

    String availability(Context c,List<String> actions,boolean complete) {
        var e=c.entry();
        boolean started=c.detail().history().appliedAt()!=null;
        boolean future=!started && c.day().isBefore(e.startDate());
        if (future && e.employee().employeeStatus()!=EmployeeStatus.RESIGNED) return null;
        if (started && (!routing.operate(c.actor(),c.target(),RETURN) || !c.day().isAfter(e.startDate()))) return null;
        String problem=review(c,complete,started);
        if (!started && permanent(c,problem) && routing.operate(c.actor(),c.target(),CANCEL_TI))
            actions.add("recover");
        if (problem==null) actions.add(!started?"apply":c.day().isAfter(e.endDate())?"return":"early-return");
        else if (!future && !e.blocked() && !"UNKNOWN_ISSUE".equals(problem)) actions.add("record-issue");
        return problem==null?null:message(problem);
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public String execute(Context c,String command,String reason) {
        boolean started=c.detail().history().appliedAt()!=null;
        boolean recovery=command.equals("recover");
        boolean recording=command.equals("record-issue");
        var e=c.entry();
        if (started) {
            if (!routing.operate(c.actor(),c.target(),RETURN)) throw AuthorizationService.denied();
            if (!c.day().isAfter(e.startDate()) || (!recording && !command.equals(c.day().isAfter(e.endDate())?"return":"early-return")))
                throw stale();
        } else {
            if (recovery && !routing.operate(c.actor(),c.target(),CANCEL_TI)) throw AuthorizationService.denied();
            if (!recovery && (!recording && !command.equals("apply") || c.day().isBefore(e.startDate()))) throw stale();
        }
        var problem=review(c,checks.evidence(c.id()),started);
        if (recording) {
            if (problem==null || c.entry().blocked()) throw stale();
            return problem;
        }
        if (recovery) {
            if (!permanent(c,problem)) throw new ConflictException("Chưa đủ điều kiện hủy kế hoạch.");
            if (sql.update("""
                    update workflow_requests set status='CANCELLED',cancelled_at=clock_timestamp(),decided_at=null,
                    cancellation_reason=?,updated_by_id=?,updated_at=clock_timestamp(),version=version+1
                    where id=? and version=? and status='APPROVED' and application_key is null
                    """,reason,c.actor().accountId(),c.id(),c.version())!=1) throw stale();
            return null;
        }
        if (problem!=null) return problem;
        if (started) resume(c,reason); else start(c,reason);
        // Do not alter account status, credentials, assignments or grants. Force fresh authorization.
        sql.update("update user_accounts set token_version=token_version+1,version=version+1 where employee_id=?",
                c.target().employee());
        return null;
    }

    private void start(Context c,String reason) {
        long employee=c.target().employee(),actor=c.actor().accountId();
        String key="TEMPORARY_INACTIVE:"+c.id();
        if (sql.update("""
                update employee_status_periods set effective_to=? where employee_id=? and status='ACTIVE'
                 and effective_to is null and effective_from<?
                """,c.day(),employee,c.day())!=1) throw stale();
        long period=period(c,"TEMPORARILY_INACTIVE",c.entry().endDate().plusDays(1));
        change(c,"ACTIVE","TEMPORARILY_INACTIVE");
        sql.update("""
                insert into workflow_applications(request_id,request_type,target_employee_id,business_date,
                    application_key,applied_at,actor_id,before_data,after_data)
                values(?,'TEMPORARY_INACTIVE',?,?,?,clock_timestamp(),?,'{"status":"ACTIVE"}'::jsonb,?::jsonb)
                """,c.id(),employee,c.day(),key,actor,json.writeValueAsString(Map.of("status","TEMPORARILY_INACTIVE",
                "period",period,"end",c.entry().endDate(),"reason",reason)));
        if (sql.update("""
                update workflow_requests set application_key=?,updated_by_id=?,updated_at=clock_timestamp(),version=version+1
                where id=? and version=? and status='APPROVED' and effective_date=? and application_key is null
                """,key,actor,c.id(),c.version(),c.day())!=1) throw stale();
    }

    private void resume(Context c,String reason) {
        if (sql.update("""
                update temporary_inactive_requests set actual_end_date=?,ended_by_id=?,ended_at=clock_timestamp(),
                end_reason=? where request_id=? and actual_end_date is null
                """,c.day().minusDays(1),c.actor().accountId(),reason,c.id())!=1) throw stale();
        if (!c.day().isAfter(c.entry().endDate()) && sql.update("""
                update employee_status_periods set effective_to=? where source_request_id=?
                and status='TEMPORARILY_INACTIVE' and effective_from<? and effective_to>?
                """,c.day(),c.id(),c.day(),c.day())!=1) throw stale();
        period(c,"ACTIVE",null);
        change(c,"TEMPORARILY_INACTIVE","ACTIVE");
        // The V5 trigger increments the version when stamping actual_end_date.
        if (sql.update("""
                update workflow_requests set status='COMPLETED',updated_by_id=?,updated_at=clock_timestamp()
                where id=? and version=? and status='APPROVED' and application_key is not null
                """,c.actor().accountId(),c.id(),c.version()+1)!=1) throw stale();
    }

    private long period(Context c,String status,LocalDate end) {
        return sql.queryForObject("""
                insert into employee_status_periods(employee_id,status,effective_from,effective_to,source_request_id,actor_username)
                select ?,?,?,?,?,username from user_accounts where id=? returning id
                """,Long.class,c.target().employee(),status,c.day(),end,c.id(),c.actor().accountId());
    }

    private void change(Context c,String old,String next) {
        if (sql.update("""
                update employees set status=?,version=version+1,updated_at=clock_timestamp(),updated_by=?
                where id=? and status=? and actual_join_date<=? and termination_date is null
                """,next,c.actor().accountId().toString(),c.target().employee(),old,c.day())!=1) throw stale();
    }
}
