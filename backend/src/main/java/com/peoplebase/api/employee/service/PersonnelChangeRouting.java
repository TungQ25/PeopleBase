package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.auth.service.AuthorizationService.Grant;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.employee.dto.PersonnelChange.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.*;

import static com.peoplebase.api.employee.service.PersonnelChangeAccess.*;
import static com.peoplebase.api.lifecycle.enums.PersonnelChangeActionType.DEPARTMENT_TRANSFER;
import static com.peoplebase.api.organization.enums.ManagementLevel.*;

@Component
@RequiredArgsConstructor
class PersonnelChangeRouting {
    static final String SUBMIT = "personnel_change.submit";
    static final String CANCEL = "personnel_change.cancel";
    static final String MINOR = "personnel_change.decide_minor";
    static final String HR = "personnel_change.decide_major_hr";
    static final String CEO_STEP = "personnel_change.decide_major_ceo";
    private final AuthorizationService auth;
    private final JdbcTemplate sql;

    record Plan(Detail detail, LocalDate day, Long head, boolean guarded, String kind, String problem) {
        boolean escalation() { return kind.startsWith("ESCALATED_"); }
        boolean twoSteps() { return kind.equals("MAJOR"); }
        long target() { return detail.entry().employee().employeeId(); }
        String code(int step) {
            if (escalation()) return "CEO_ESCALATION";
            if (!twoSteps()) return "MINOR_HR";
            return step == 1 ? "MAJOR_HR" : "MAJOR_CEO";
        }
        String permission(int step) {
            if (escalation() || step == 2) return CEO_STEP;
            return twoSteps() ? HR : MINOR;
        }
    }
    record Route(long draftVersion, String kind, List<Long> first, Long ceo, String reason,
                 String replacedStep, long source, LocalDate proposedDate, Evidence submittedBy) {
        List<Long> candidates(int step) { return step == 1 ? first : ceo == null ? List.of() : List.of(ceo); }
    }
    record Proof(String source, String scope, Long grantId, Long roleId, Long assignmentId, String level) {}
    record Evidence(long account, LocalDate day, String permission, Proof authority, Long protectedPermissionId,
                    Grant lifecycleRead, Grant employeeRead, Grant protectedRead, Grant protectedWrite,
                    Long head, Long currentAssignment, Long appointment, Long hrGrant) {}

    Plan inspect(Detail d, LocalDate day) {
        long target = d.entry().employee().employeeId();
        Long head = sql.query("""
                select m.manager_id from manager_assignments m join departments h on h.id=m.department_id
                where h.is_hr_department and m.effective_period @> ?::date
                """, (r,n)->r.getLong(1),day).stream().findFirst().orElse(null);
        boolean escalation = head != null && (head == target || Boolean.TRUE.equals(sql.queryForObject(
                "select employee_id=? from user_accounts where id=?",Boolean.class,head,d.requesterId())));
        String kind = (escalation ? "ESCALATED_" : "") + (major(d) ? "MAJOR" : "MINOR");
        return new Plan(d,day,head,auth.protectedEmployees(day).contains(target),kind,invalidPlan(d,day,target));
    }

    static boolean major(Detail d) {
        return d.actions().stream().anyMatch(a -> a.type()==DEPARTMENT_TRANSFER ||
                a.level()==DEPARTMENT_MANAGER || d.source().level()==DEPARTMENT_MANAGER && a.level()!=null);
    }

    private String invalidPlan(Detail d, LocalDate day, long target) {
        LocalDate proposed = d.entry().proposedEffectiveDate();
        if (d.current()==null || d.current().id()!=d.source().id()
                || d.source().to()!=null && !proposed.isBefore(d.source().to())) return "SOURCE_CHANGED";
        if (proposed.isBefore(day)) return "DATE_PASSED";
        if (d.reason()==null || d.reason().isBlank() || d.actions().isEmpty() || d.actions().size()>2)
            return "INVALID_PLAN";
        try {
            PersonnelChangePlan.validate(new Draft(target,d.source().id(),proposed,d.reason(),d.actions(),null),d.source());
        } catch (BusinessRuleException invalid) { return "INVALID_PLAN"; }
        boolean valid = Boolean.TRUE.equals(sql.queryForObject("""
                select exists(select from employees e join workflow_requests w on w.target_employee_id=e.id
                  join teams t on t.id=? join departments h on h.id=t.department_id
                  where e.id=? and e.status='ACTIVE' and e.actual_join_date<=? and w.id=?
                    and w.evidence_asset_id is null and t.active and h.active and h.id=?)
                """,Boolean.class,d.proposed().teamId(),target,day,d.entry().id(),d.proposed().departmentId()));
        return valid ? null : "INVALID_PLAN";
    }

    private Grant grant(Access a, Plan p, String permission) {
        var d = p.detail();
        if (!a.date().equals(p.day()) || d.proposed().departmentId()==null || d.proposed().teamId()==null) return null;
        return moveGrant(a,permission,d.source(),d.proposed().departmentId(),d.proposed().teamId());
    }

    boolean allows(Access a, Plan p, String permission) {
        return grant(a,p,VIEW)!=null && grant(a,p,PROFILE)!=null && grant(a,p,permission)!=null
                && (!p.guarded() || grant(a,p,PROTECTED)!=null && grant(a,p,WRITE_PROTECTED)!=null);
    }

    // A role or appointment establishes business eligibility only. The action grant is independent.
    boolean eligible(Access a, Plan p, int step) {
        if (a.owner() || a.employeeId()==null || a.accountId()==p.detail().requesterId()
                || a.employeeId()==p.target() || a.level()==null || !allows(a,p,p.permission(step))) return false;
        if (!Boolean.TRUE.equals(sql.queryForObject("""
                select exists(select from employees where id=? and status='ACTIVE' and actual_join_date<=?
                  and (termination_date is null or termination_date>=?))
                """,Boolean.class,a.employeeId(),p.day(),p.day()))) return false;
        boolean manager = Objects.equals(p.head(),a.employeeId()) && a.roles().contains("HR_MANAGER")
                && a.level()==DEPARTMENT_MANAGER;
        return switch (p.permission(step)) {
            case MINOR -> manager || a.roles().contains("HR_SPECIALIST");
            case HR -> manager;
            case CEO_STEP -> a.level()==CEO;
            default -> false;
        };
    }

    List<Long> candidates(Plan p, int step, List<Long> pinned) {
        var users = sql.query("""
                select u.id,u.username from user_accounts u join employee_assignments a on a.employee_id=u.employee_id
                join employees e on u.employee_id=e.id and e.status='ACTIVE'
                where u.status='ACTIVE' and a.effective_period @> ?::date and
                 (a.management_level='CEO' or exists(select from account_roles g join roles r on r.id=g.role_id
                   where g.account_id=u.id and r.code in ('HR_SPECIALIST','HR_MANAGER') and r.active
                     and g.valid_from<=clock_timestamp() and (g.valid_to is null or g.valid_to>clock_timestamp())))
                order by u.id
                """,(r,n)->Map.entry(r.getLong(1),r.getString(2)),p.day());
        List<Long> allowed = new ArrayList<>();
        for (var user : users) {
            if (pinned!=null && !pinned.contains(user.getKey())) continue;
            try {
                Access candidate = auth.access(user.getValue());
                if (candidate.accountId().equals(user.getKey()) && eligible(candidate,p,step)) allowed.add(candidate.accountId());
            } catch (AccessDeniedException inactive) {
                // A disabled account or ineligible employee is not a candidate.
            }
        }
        return List.copyOf(allowed);
    }

    Route route(Access actor, Plan p) {
        var first = candidates(p,1,null);
        if (first.isEmpty() || (p.twoSteps() || p.escalation()) && first.size()!=1) return null;
        var second = p.twoSteps() ? candidates(p,2,null) : List.<Long>of();
        if (p.twoSteps() && (second.size()!=1 || first.contains(second.getFirst()))) return null;
        var d = p.detail();
        String replaced = p.escalation() ? (p.kind().endsWith("MAJOR") ? "MAJOR_HR" : "MINOR_HR") : null;
        return new Route(d.version(),p.kind(),first,second.isEmpty()?null:second.getFirst(),
                p.escalation()?"HR_HEAD_REQUESTER_OR_TARGET":"STANDARD",replaced,d.source().id(),
                d.entry().proposedEffectiveDate(),evidence(actor,p,SUBMIT));
    }

    long permissionId(String code) {
        return sql.queryForObject("select id from permissions where active and code=?",Long.class,code);
    }

    Evidence evidence(Access a, Plan p, String permission) {
        if (!allows(a,p,permission)) throw AuthorizationService.denied();
        var source = grant(a,p,permission);
        String scope = source.scope().name();
        Proof proof = null;
        if (a.owner()) proof = new Proof("SYSTEM_OWNER",scope,null,null,null,null);
        if (a.level()!=null && a.level().name().equals(source.source())) {
            proof = sql.query("""
                    select x.id from employee_assignments x join management_level_permissions m
                      on m.management_level=x.management_level join permissions v on v.id=m.permission_id
                    where x.employee_id=? and x.effective_period @> ?::date and x.management_level=?
                      and m.scope=? and v.active and v.code=?
                    """,(r,n)->new Proof("MANAGEMENT_LEVEL",scope,null,null,r.getLong(1),source.source()),
                    a.employeeId(),p.day(),source.source(),scope,permission).stream().findFirst().orElse(null);
        }
        if (proof==null && a.roles().contains(source.source())) {
            proof = sql.query("""
                    select g.id,r.id from account_roles g join roles r on r.id=g.role_id
                    join role_permissions m on m.role_id=r.id join permissions v on v.id=m.permission_id
                    where g.account_id=? and r.active and r.code=? and r.default_scope=? and v.active and v.code=?
                      and g.valid_from<=clock_timestamp() and (g.valid_to is null or g.valid_to>clock_timestamp())
                      and (r.code<>'HR_MANAGER' or exists(select from manager_assignments h
                           where h.id=g.hr_appointment_id and h.manager_id=? and h.effective_period @> ?::date))
                    """,(r,n)->new Proof("ROLE",scope,r.getLong(1),r.getLong(2),null,null),
                    a.accountId(),source.source(),scope,permission,a.employeeId(),p.day()).stream().findFirst().orElse(null);
        }
        if (proof==null) throw AuthorizationService.denied();
        Long[] ids = sql.queryForObject("""
                select (select id from employee_assignments where employee_id=? and effective_period @> ?::date),
                       (select id from manager_assignments where manager_id=? and effective_period @> ?::date),
                       (select g.id from account_roles g join roles r on r.id=g.role_id
                        where g.account_id=? and r.code=? and r.active and g.valid_from<=clock_timestamp()
                          and (g.valid_to is null or g.valid_to>clock_timestamp()))
                """, (r,n)->new Long[]{r.getObject(1,Long.class),r.getObject(2,Long.class),r.getObject(3,Long.class)},
                a.employeeId(),p.day(),a.employeeId(),p.day(),a.accountId(),
                Objects.equals(a.employeeId(),p.head())?"HR_MANAGER":"HR_SPECIALIST");
        return new Evidence(a.accountId(),p.day(),permission,proof,p.guarded()?permissionId(WRITE_PROTECTED):null,
                    grant(a,p,VIEW),grant(a,p,PROFILE),p.guarded()?grant(a,p,PROTECTED):null,
                    p.guarded()?grant(a,p,WRITE_PROTECTED):null,p.head(),ids[0],ids[1],ids[2]);
    }
}
