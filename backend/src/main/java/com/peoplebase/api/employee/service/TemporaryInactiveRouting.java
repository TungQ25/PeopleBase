package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.enums.DataScopeType;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.auth.service.AuthorizationService.Grant;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.organization.service.EmployeeAssignmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.*;

import static com.peoplebase.api.employee.service.PersonnelChangeAccess.*;

@Component
@RequiredArgsConstructor
class TemporaryInactiveRouting {
    static final String RES_MANAGER="RES_MANAGER", RES_HR="RES_HR";
    static final String PREFIX="temporary_inactive.";
    static final String MANAGER="TI_MANAGER", HR="TI_HR";
    static final String APPLY="lifecycle.apply", RETURN=PREFIX+"return", CANCEL_TI=PREFIX+"cancel";
    private final AuthorizationService auth;
    private final EmployeeAssignmentService assignments;
    private final JdbcTemplate sql;

    record Target(long employee,Long department,Long team,boolean guarded,Long m1,Long m2) {
        boolean manager(Long who) { return who!=null && (who.equals(m1) || who.equals(m2)); }
        boolean noManager() { return m1==null && m2==null; }
    }

    private static Long id(Employee e) { return e==null?null:e.getId(); }

    Target target(long employee,LocalDate day) {
        var assignment=assignments.effectiveAssignment(employee,day);
        var line=assignments.reportingLine(assignment,day);
        return new Target(employee,assignment==null || assignment.getDepartment()==null?null:assignment.getDepartment().getId(),
                assignment==null || assignment.getTeam()==null?null:assignment.getTeam().getId(),
                auth.protectedEmployees(day).contains(employee),id(line.m1()),id(line.m2()));
    }

    boolean hr(Access a) {
        // AuthorizationService includes HR_MANAGER only for its effective HR appointment.
        return a.roles().contains("HR_SPECIALIST") || a.roles().contains("HR_MANAGER");
    }

    boolean operator(Access a,Target t) {
        return (a.owner() || a.roles().contains("HR_MANAGER")) && !Objects.equals(a.employeeId(),t.employee());
    }

    boolean managed(Access a,Target t,String permission) {
        return !Objects.equals(a.employeeId(),t.employee()) && covers(a,VIEW,t.department(),t.team())
                && covers(a,PROFILE,t.department(),t.team()) && covers(a,permission,t.department(),t.team())
                && (!t.guarded() || covers(a,PROTECTED,t.department(),t.team())
                && covers(a,WRITE_PROTECTED,t.department(),t.team()));
    }

    boolean authored(Access a,Target t,String permission) {
        if (Objects.equals(a.employeeId(),t.employee()))
            return auth.canSelf(a,"employee.view_self",t.employee()) && auth.canSelf(a,permission,t.employee());
        return (a.owner() || t.manager(a.employeeId()) || hr(a)) && managed(a,t,permission);
    }

    boolean create(Access a,Target t) {
        return authored(a,t,PREFIX+(Objects.equals(a.employeeId(),t.employee())?"create_self":"create_for_others"));
    }

    boolean operate(Access a,Target t,String permission) {
        return operator(a,t) && a.hasOrganization(permission) && managed(a,t,permission);
    }

    static String permission(String code) {
        return switch(code) {
            case RES_MANAGER -> "resignation.decide_manager";
            case RES_HR -> "resignation.decide_hr";
            case MANAGER -> PREFIX+"decide_manager";
            case HR -> PREFIX+"decide_hr";
            default -> throw AuthorizationService.denied();
        };
    }

    record Route(String code, Long m1, Long m2, Long original, List<Long> candidates) {
        Long assigned() { return candidates.size()==1?candidates.getFirst():null; }
    }

    private record Candidate(long account,long employee,String username,boolean active) {}

    Route route(Target t,String step,long author,Long prior,LocalDate date) {
        boolean manager=MANAGER.equals(step) || RES_MANAGER.equals(step);
        var candidates=sql.query("""
                select u.id,u.employee_id,u.username,u.status='ACTIVE' and e.status='ACTIVE' and e.actual_join_date<=?
                  from user_accounts u join employees e on e.id=u.employee_id
                 where case when ? then e.id in (?,?)
                     else exists(select from account_roles g join roles r on r.id=g.role_id
                         where g.account_id=u.id and r.code in ('HR_SPECIALIST','HR_MANAGER') and r.active
                           and g.valid_from<=clock_timestamp() and (g.valid_to is null or g.valid_to>clock_timestamp())) end
                 order by case when e.id=? then 0 else 1 end,u.id
                """,(r,n)->new Candidate(r.getLong(1),r.getLong(2),r.getString(3),r.getBoolean(4)),
                date,manager,t.m1(),t.m2(),t.m1());
        Long original=null;
        List<Long> eligible=new ArrayList<>();
        for (var c:candidates) {
            if (manager && Objects.equals(c.employee(),t.m1()!=null?t.m1():t.m2())) original=c.account();
            if (!c.active() || c.employee()==t.employee() || c.account()==author || Objects.equals(c.account(),prior)) continue;
            try {
                var a=auth.access(c.username());
                if (!date.equals(a.date()) || a.level()==null || !managed(a,t,permission(step))) continue;
                if (RES_HR.equals(step) && !a.hasOrganization(permission(step))) continue;
                if (manager ? t.manager(a.employeeId()) : hr(a)) eligible.add(c.account());
                if (manager && !eligible.isEmpty()) break;
            } catch (AccessDeniedException ignored) {
                // An unavailable incumbent still occupies the office. The step cannot be skipped.
            }
        }
        return new Route(step,t.m1(),t.m2(),original,List.copyOf(eligible));
    }

    record Proof(String source,String scope,Long grantId,Long roleId,Long assignmentId,String level) {}

    Proof proof(Access a,Target t,String permission) {
        if (!managed(a,t,permission) || a.owner()) throw AuthorizationService.denied();
        for (Grant g:a.grants()) {
            if (!g.permission().equals(permission) || !coversTarget(a,t,g.scope())) continue;
            String scope=g.scope().name();
            if (permission(RES_HR).equals(permission) && !"ORGANIZATION".equals(scope)) continue;
            if (a.level()!=null && g.source().equals(a.level().name())) {
                var proof=sql.query("""
                        select x.id from employee_assignments x join management_level_permissions m
                          on m.management_level=x.management_level join permissions p on p.id=m.permission_id
                        where x.employee_id=? and x.effective_period @> ?::date and m.management_level=?
                          and m.scope=? and p.code=? and p.active
                        """,(r,n)->new Proof("MANAGEMENT_LEVEL",scope,null,null,r.getLong(1),g.source()),
                        a.employeeId(),a.date(),g.source(),scope,permission);
                if (!proof.isEmpty()) return proof.getFirst();
            }
            if (!a.roles().contains(g.source())) continue;
            var proof=sql.query("""
                    select g.id,r.id from account_roles g join roles r on r.id=g.role_id
                    join role_permissions rp on rp.role_id=r.id join permissions p on p.id=rp.permission_id
                    where g.account_id=? and r.active and r.code=? and r.default_scope=? and p.active and p.code=?
                      and g.valid_from<=clock_timestamp() and (g.valid_to is null or g.valid_to>clock_timestamp())
                      and (r.code<>'HR_MANAGER' or exists(select from manager_assignments m join departments d
                        on d.id=m.department_id where m.id=g.hr_appointment_id and m.manager_id=? and d.is_hr_department
                        and m.effective_period @> ?::date))
                    """,(r,n)->new Proof("ROLE",scope,r.getLong(1),r.getLong(2),null,null),
                    a.accountId(),g.source(),scope,permission,a.employeeId(),a.date());
            if (!proof.isEmpty()) return proof.getFirst();
        }
        throw AuthorizationService.denied();
    }

    private boolean coversTarget(Access a,Target t,DataScopeType scope) {
        return switch (scope) {
            case ORGANIZATION -> true;
            case DEPARTMENT -> t.department()!=null && t.department().equals(a.departmentId());
            case TEAM -> t.team()!=null && t.team().equals(a.teamId());
            case SELF -> false;
        };
    }
}
