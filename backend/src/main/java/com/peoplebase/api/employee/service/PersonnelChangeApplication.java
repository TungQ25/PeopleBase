package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.auth.service.RoleAdministrationService;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.employee.dto.PersonnelChange.*;
import com.peoplebase.api.employee.service.PersonnelChangeRouting.Plan;
import com.peoplebase.api.organization.entity.ManagerAssignment;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.organization.service.LeadershipGuard;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.util.*;

import static com.peoplebase.api.employee.service.PersonnelApplicationPolicy.*;
import static com.peoplebase.api.employee.service.PersonnelApplicationPolicy.Problem.*;
import static com.peoplebase.api.employee.service.PersonnelChangeAccess.reader;
import static com.peoplebase.api.employee.service.PersonnelChangeRouting.CANCEL;
import static com.peoplebase.api.workflow.enums.WorkflowRequestStatus.*;

@Service
@RequiredArgsConstructor
public class PersonnelChangeApplication {
    private final JdbcTemplate sql;
    private final AuthorizationService auth;
    private final PersonnelChangeQuery query;
    private final PersonnelChangeRouting routing;
    private final LeadershipGuard audit;
    private final EmployeeIdentityService calendar;
    private final Clock clock;
    private final EntityManager em;
    private final RoleAdministrationService roles;
    private final ObjectMapper json;

    static void lockPlans(JdbcTemplate sql, long employee) {
        sql.queryForList("select pg_advisory_xact_lock(hashtextextended('personnel-change:' || ?::text,0))",employee);
    }

    static boolean reserved(JdbcTemplate sql,long employee,long id) {
        return Boolean.TRUE.equals(sql.queryForObject("""
                select exists(select from workflow_requests where target_employee_id=?
                    and request_type='PERSONNEL_CHANGE' and status='APPROVED' and id<>?)
                """,Boolean.class,employee,id));
    }

    private static ConflictException stale() {
        return new ConflictException("Trạng thái hoặc phiên bản đề xuất đã thay đổi. Vui lòng tải lại.");
    }

    private record Review(Access actor, Plan plan, boolean complete, boolean allowed, Term ending,
                          Problem problem, boolean recoverable) {
        Detail detail() { return plan.detail(); }
        long id() { return detail().entry().id(); }
        boolean endsHead() { return ending!=null && ending.hr(); }
        boolean scheduled() { return detail().entry().effectiveDate().isAfter(plan.day()); }
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public ApplicationStatus status(String username,long id,long version) {
        var actor=reader(auth.access(username));
        var d=query.detail(actor,id);
        var day=calendar.businessDateContext(clock).date();
        if (version!=d.version() || !actor.date().equals(day)) throw stale();
        if (d.entry().status()==APPLIED)
            return new ApplicationStatus(version,day,"APPLIED",query.approvalEvidenceComplete(d),
                    query.receipt(d.entry()),null,false,false,false,false);
        if (d.entry().status()!=APPROVED) throw PersonnelChangeQuery.missing();
        var r=review(actor,d);
        boolean due=!r.scheduled() && r.problem()==null && r.allowed();
        boolean retry=d.entry().blocked();
        String state=r.scheduled()?"SCHEDULED":r.problem()==DATE_PASSED?"DATE_PASSED":
                r.problem()!=null || retry?"BLOCKED":"DUE";
        return new ApplicationStatus(version,day,state,r.complete(),null,
                r.problem()==null || !r.allowed()?null:r.problem().message,due && !retry,due && retry,
                r.recoverable(),due && r.endsHead());
    }

    // Use the EMP-03 policy/employee/account lock order. Read all mutable inputs after waiting.
    private Review locked(String username,long id,long version) {
        long employee=sql.query("""
                select target_employee_id from workflow_requests where id=? and request_type='PERSONNEL_CHANGE'
                for update
                """,(r,n)->r.getLong(1),id).stream().findFirst().orElseThrow(PersonnelChangeQuery::missing);
        lockPlans(sql,employee);
        sql.queryForList("select id from user_accounts where account_type='SYSTEM_OWNER' for update");
        sql.queryForList("select id from employees where id=? for update",employee);
        sql.queryForList("select id from user_accounts where employee_id=? or username=? order by id for update",employee,username);
        var date=calendar.lockBusinessDate(clock).date();
        audit.lockPersonnelHierarchy();
        sql.queryForList("select id from approval_tasks where request_id=? for share",id);
        sql.queryForList("select id from workflow_issues where request_id=? for update",id);
        var a=reader(auth.access(username));
        var d=query.detail(a,id);
        if (!date.equals(a.date()) || !calendar.businessDate(clock.instant()).equals(date)
                || d.version()!=version || d.entry().status()!=APPROVED) throw stale();
        var review=review(a,d);
        if (!review.allowed()) throw AuthorizationService.denied();
        return review;
    }

    private Review review(Access a,Detail d) {
        Plan p=routing.inspect(d,a.date());
        boolean complete=query.approvalEvidenceComplete(d);
        boolean allowed=authority(a,p.head()) && routing.allows(a,p,APPLY);
        var terms=sql.query("""
                select m.id,m.department_id,m.team_id,m.management_level,m.effective_from,m.effective_to,
                       coalesce(h.is_hr_department,false),m.source_request_id is null and m.personnel_action_id is null
                from manager_assignments m left join departments h on h.id=m.department_id
                where m.manager_id=? and (m.effective_to is null or m.effective_to>?) order by m.effective_from
                """,(r,n)->new Term(r.getLong(1),r.getObject(2,Long.class),r.getObject(3,Long.class),
                ManagementLevel.valueOf(r.getString(4)),r.getObject(5,LocalDate.class),r.getObject(6,LocalDate.class),
                r.getBoolean(7),r.getBoolean(8)),p.target(),p.day());
        Term ending=terms.stream().filter(t->!t.from().isAfter(p.day()) && !t.compatible(d.proposed()))
                .findFirst().orElse(null);
        Problem problem=problem(p,complete,terms,ending);
        boolean recoverable=allowed && complete && problem!=null && problem.permanent()
                && a.hasOrganization(CANCEL) && routing.allows(a,p,CANCEL);
        return new Review(a,p,complete,allowed,ending,problem,recoverable);
    }

    private Problem problem(Plan p,boolean complete,List<Term> terms,Term ending) {
        var d=p.detail();
        long id=d.entry().id();
        if (!complete) return APPROVAL_EVIDENCE;
        if (exists("""
                select from workflow_applications where request_id=?
                union all select from employee_assignments where source_request_id=?
                union all select from manager_assignments where source_request_id=?
                union all select from audit_logs where entity_type='PersonnelChange' and entity_id=?
                    and action='PERSONNEL_CHANGE_APPLIED'
                """,id,id,id,id)) return OUTPUT_EXISTS;
        // Only issues emitted by this writer may be cleared, and only on a successful revalidation.
        if (d.entry().blocked() && exists("""
                select from workflow_issues i where request_id=? and state='OPEN' and blocking
                and not exists(select from audit_logs l where l.entity_type='PersonnelChange'
                    and l.entity_id=i.request_id and l.action='PERSONNEL_CHANGE_APPLY_BLOCKED'
                    and l.after_data#>>'{values,issueId}'=i.id::text and l.after_data#>>'{values,issue}'=i.code)
                """,id)) return BLOCKED;
        var boundary=boundary(p.day(),d.entry().effectiveDate(),d.current()!=null && d.current().id()==d.source().id(),
                d.source().from());
        if (boundary!=null) return boundary;
        if (!exists("select from teams t join departments h on h.id=t.department_id where t.id=? and h.id=? and t.active and h.active",
                d.proposed().teamId(),d.proposed().departmentId())) return DESTINATION_INACTIVE;
        if (p.problem()!=null) return INVALID_PLAN;
        if (reserved(sql,p.target(),id)) return RESERVED;
        if (ResignationChecks.conflict(sql,p.target(),p.day())) return INVALID_PLAN;
        if (TemporaryInactiveChecks.reserved(sql,p.target(),p.day())) return INVALID_PLAN;
        if (exists("select from employee_assignments where employee_id=? and effective_from>?",p.target(),p.day()))
            return FUTURE_ASSIGNMENT;
        for (var term:terms) {
            if (term.compatible(d.proposed())) continue;
            if (!term.from().isBefore(p.day())) return APPOINTMENT_CONFLICT;
        }
        if (ending!=null && ending.hr() && (!ending.independent() || !validBinding(p,ending))) return HR_BINDING;
        return null;
    }

    private boolean exists(String statement,Object...args) {
        return Boolean.TRUE.equals(sql.queryForObject("select exists("+statement+")",Boolean.class,args));
    }

    private boolean validBinding(Plan p,Term term) {
        var source=p.detail().source();
        if (!source.from().equals(term.from()) || !Objects.equals(source.to(),term.to())) return false;
        return exists("""
                select from employee_assignments a join user_accounts u on u.employee_id=a.employee_id
                join account_roles g on g.account_id=u.id join roles r on r.id=g.role_id
                join organization_settings s on s.approved_at<=clock_timestamp() and s.effective_from<=a.effective_from
                    and (s.effective_to is null or s.effective_to>a.effective_from)
                where a.id=? and a.provenance='MANAGER_APPOINTMENT' and r.code='HR_MANAGER'
                    and g.hr_appointment_id=? and g.revoked_by_id is null
                    and g.valid_from=(a.effective_from::timestamp at time zone s.business_timezone)
                    and (a.effective_to is null and g.valid_to is null or a.effective_to is not null
                        and exists(select from organization_settings e where e.approved_at<=clock_timestamp()
                            and e.effective_from<=a.effective_to and (e.effective_to is null or e.effective_to>a.effective_to)
                            and g.valid_to=(a.effective_to::timestamp at time zone e.business_timezone)))
                """,source.id(),term.id());
    }

    @Transactional
    public Outcome apply(String username,long id,Apply input) {
        var r=locked(username,id,input.version());
        if (r.scheduled()) throw new ConflictException("Chưa đến ngày áp dụng.");
        if (r.endsHead() && !canEndHead(r.actor())) {
            if (r.actor().owner() && r.problem()==null) return block(r,HR_BINDING);
            throw AuthorizationService.denied();
        }
        if (r.problem()==BLOCKED || r.problem()==OUTPUT_EXISTS) throw new ConflictException(r.problem().message);
        if (r.problem()!=null) return block(r,r.problem());
        if (r.endsHead() && !Boolean.TRUE.equals(input.confirmHrManagerEnd())) return block(r,HR_CONFIRMATION_REQUIRED);
        if (!r.endsHead() && Boolean.TRUE.equals(input.confirmHrManagerEnd())) throw stale();
        String reason=input.reason().strip();
        var plan=r.plan();
        var d=r.detail();
        var a=r.actor();
        String key="PERSONNEL_CHANGE:"+id;
        var before=snapshot(d.source().id());
        Long grant=null;
        if (r.ending()!=null) {
            var term=em.find(ManagerAssignment.class,r.ending().id());
            if (r.endsHead()) grant=roles.decideHrGrant(username,term,plan.day(),input.confirmHrManagerEnd(),reason);
            term.setEffectiveTo(plan.day());
            em.flush();
            var change=new LinkedHashMap<String,String>();
            change.put("effectiveTo",plan.day().toString());
            change.put("requestId",Long.toString(id));
            if (grant!=null) change.put("hrManagerGrantId",grant.toString());
            audit.audit(a,"MANAGER_TERMINATED","ManagerAssignment",term.getId(),
                    Map.of("effectiveTo",Objects.toString(r.ending().to(),"OPEN")),change,reason);
        }
        long result=assign(r,reason);
        var after=snapshot(result);
        after.put("applicationKey",key);
        after.put("requestId",Long.toString(id));
        after.put("effectiveDate",plan.day().toString());
        if (r.ending()!=null) after.put("endedAppointment",Long.toString(r.ending().id()));
        if (grant!=null) after.put("endedHrGrant",grant.toString());
        audit.audit(a,"EMPLOYEE_ASSIGNMENT_CHANGED","EmployeeAssignment",result,before,after,reason);
        sql.update("""
                insert into workflow_applications(request_id,request_type,target_employee_id,business_date,
                    application_key,applied_at,actor_id,before_data,after_data)
                values(?,'PERSONNEL_CHANGE',?,?,?,clock_timestamp(),?,?::jsonb,?::jsonb)
                """,id,plan.target(),plan.day(),key,a.accountId(),json.writeValueAsString(before),json.writeValueAsString(after));
        resolve(r,reason);
        if (!calendar.businessDate(clock.instant()).equals(plan.day()) || sql.update("""
                update workflow_requests set status='APPLIED',application_key=?,updated_by_id=?,
                    updated_at=clock_timestamp(),version=version+1
                where id=? and status='APPROVED' and effective_date=? and version=? and application_key is null
                """,key,a.accountId(),id,plan.day(),d.version())!=1) throw stale();
        audit.audit(a,"PERSONNEL_CHANGE_APPLIED","PersonnelChange",id,before,after,reason);
        return new Outcome(id,d.version()+1,"APPLIED",null);
    }

    // A single statement lets immediate PERIOD FKs see continuous coverage for compatible offices.
    private long assign(Review r,String reason) {
        var d=r.detail();
        var next=d.proposed();
        return sql.query("""
                with prior as (
                    update employee_assignments set effective_to=?,updated_at=clock_timestamp(),updated_by=?,version=version+1
                    where id=? and employee_id=? and effective_from<? and effective_period @> ?::date returning *
                )
                insert into employee_assignments(employee_id,department_id,team_id,position_id,management_level,
                    effective_from,effective_to,source_request_id,personnel_action_id,reason,provenance,reporting_profile,created_by)
                select a.employee_id,?,?,a.position_id,?,?,?,p.request_id,p.primary_action_id,?,'PERSONNEL_CHANGE',
                    case when ?='EMPLOYEE' then a.reporting_profile end,?
                from prior a join personnel_change_requests p on p.from_assignment_id=a.id and p.request_id=?
                returning id
                """,(row,n)->row.getLong(1),r.plan().day(),r.actor().accountId().toString(),d.source().id(),
                r.plan().target(),r.plan().day(),r.plan().day(),next.departmentId(),next.teamId(),next.level().name(),
                r.plan().day(),d.source().to(),reason,next.level().name(),r.actor().accountId().toString(),r.id())
                .stream().findFirst().orElseThrow(PersonnelChangeApplication::stale);
    }

    private Map<String,String> snapshot(long id) {
        return sql.queryForObject("""
                select id,employee_id,department_id,team_id,position_id,management_level,effective_from,effective_to,provenance
                from employee_assignments where id=?
                """,(row,n)->{
            Map<String,String> values=new LinkedHashMap<>();
            for (String field:List.of("id","employee_id","department_id","team_id","position_id","management_level",
                    "effective_from","effective_to","provenance"))
                values.put(field,Objects.toString(row.getString(field),"OPEN"));
            return values;
        },id);
    }

    private Outcome block(Review r,Problem problem) {
        if (r.detail().issues().stream().anyMatch(i->i.blocking() && "OPEN".equals(i.state()) && problem.name().equals(i.code())))
            throw new ConflictException(problem.message);
        long issue=sql.queryForObject("""
                insert into workflow_issues(request_id,code,blocking,reason,created_by_id)
                values(?,?,true,?,?) returning id
                """,Long.class,r.id(),problem.name(),problem.message,r.actor().accountId());
        if (sql.update("""
                update workflow_requests set updated_by_id=?,updated_at=clock_timestamp(),version=version+1
                where id=? and version=? and status='APPROVED'
                """,r.actor().accountId(),r.id(),r.detail().version())!=1) throw stale();
        audit.audit(r.actor(),"PERSONNEL_CHANGE_APPLY_BLOCKED","PersonnelChange",r.id(),
                Map.of("version",Long.toString(r.detail().version())),
                Map.of("issue",problem.name(),"issueId",Long.toString(issue)),problem.message);
        return new Outcome(r.id(),r.detail().version()+1,"APPROVED",problem.message);
    }

    private void resolve(Review r,String reason) {
        sql.update("""
                update workflow_issues set state='RESOLVED',resolved_by_id=?,resolved_at=clock_timestamp(),
                    resolution_reason=?,version=version+1 where request_id=? and blocking and state='OPEN'
                """,r.actor().accountId(),reason,r.id());
    }

    @Transactional
    public Outcome recover(String username,long id,Recovery input) {
        var r=locked(username,id,input.version());
        if (!r.actor().hasOrganization(CANCEL) || !routing.allows(r.actor(),r.plan(),CANCEL))
            throw AuthorizationService.denied();
        if (!r.recoverable()) throw new ConflictException("Chưa đủ điều kiện hủy kế hoạch đã duyệt.");
        String reason=input.reason().strip();
        if (sql.update("""
                update workflow_requests set status='CANCELLED',decided_at=null,cancellation_reason=?,
                    cancelled_at=clock_timestamp(),updated_at=clock_timestamp(),updated_by_id=?,version=version+1
                where id=? and version=? and status='APPROVED' and application_key is null
                """,reason,r.actor().accountId(),id,input.version())!=1) throw stale();
        resolve(r,reason);
        audit.audit(r.actor(),"PERSONNEL_CHANGE_RECOVERED","PersonnelChange",id,
                Map.of("status","APPROVED","problem",r.problem().name(),"effectiveDate",r.detail().entry().effectiveDate().toString()),
                Map.of("status","CANCELLED","version",Long.toString(input.version()+1)),reason);
        return new Outcome(id,input.version()+1,"CANCELLED",null);
    }
}
