package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.enums.DataScopeType;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.auth.service.AuthorizationService.Location;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class LifecycleTaskAccess {
    static final String PREFIX="lifecycle_task.";
    private final AuthorizationService auth;
    private final JdbcTemplate sql;
    record Target(long employee, LocalDate date, List<Location> locations, boolean protectedTarget) {}

    Target target(Access actor,long employee,LocalDate resourceDate) {
        var old=auth.employeeAccess(actor,employee,resourceDate);
        var now=auth.employeeAccess(actor,employee,actor.date());
        // Resignation legitimately ends the current assignment. Historical source remains scope-bearing.
        var current=now.location().teamId()==null && now.location().departmentId()==null ? old.location():now.location();
        return new Target(employee,resourceDate,List.of(old.location(),current),old.protectedTarget() || now.protectedTarget());
    }
    static boolean covers(Access actor,String permission,List<Location> locations) {
        return actor.grants().stream().filter(g->g.permission().equals(permission)).anyMatch(g->locations.stream().allMatch(l->
                switch(g.scope()) {
                    case ORGANIZATION -> true;
                    case DEPARTMENT -> actor.departmentId()!=null && actor.departmentId().equals(l.departmentId());
                    case TEAM -> actor.teamId()!=null && actor.teamId().equals(l.teamId());
                    case SELF -> false;
                }));
    }
    boolean read(Access actor,Target t) {
        return covers(actor,PREFIX+"view",t.locations()) && base(actor,t,false);
    }
    boolean action(Access actor,Target t,String action) {
        return !Objects.equals(actor.employeeId(),t.employee()) && covers(actor,PREFIX+action,t.locations())
                && base(actor,t,true);
    }
    private boolean base(Access a,Target t,boolean write) {
        return covers(a,"lifecycle.view",t.locations()) && covers(a,"employee.view",t.locations())
                && protectedAccess(a,t,write);
    }
    boolean protectedAccess(Access a,Target t,boolean write) {
        return !t.protectedTarget() || covers(a,"employee.view_protected",t.locations())
                && (!write || covers(a,"employee.update_protected",t.locations()));
    }
    static boolean selfGrant(Access a,String permission) {
        return a.employeeId()!=null && a.grants().stream().anyMatch(g->g.permission().equals(PREFIX+permission)
                && g.scope()==DataScopeType.SELF);
    }
    boolean assignee(Access a,long account,long employee) {
        return a.accountId()==account && Objects.equals(a.employeeId(),employee);
    }
    boolean eligibleAssignee(Access manager,Target target,long account) {
        return sql.query("""
                select u.username,u.employee_id from user_accounts u join employees e on e.id=u.employee_id
                where u.id=? and u.status='ACTIVE' and u.account_type='MEMBER' and e.status='ACTIVE'
                and e.actual_join_date<=? and (e.termination_date is null or e.termination_date>=?)
                """,(r,n)-> {
            var performer=auth.access(r.getString(1));
            var person=target(manager,r.getLong(2),manager.date());
            return covers(manager,PREFIX+"manage",person.locations()) && base(manager,person,true)
                    && selfGrant(performer,"progress_self")
                    && protectedAccess(performer,target,false) && protectedAccess(performer,target,true);
        },account,manager.date(),manager.date()).stream().anyMatch(Boolean.TRUE::equals);
    }
}
