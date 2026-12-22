package com.peoplebase.api.employee.service;

import com.peoplebase.api.auth.enums.DataScopeType;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.auth.service.AuthorizationService.Grant;
import com.peoplebase.api.auth.service.AuthorizationService.Location;
import com.peoplebase.api.employee.dto.PersonnelChange.Assignment;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

import java.sql.Types;

/** Use only effective grants and managed units resolved by AuthorizationService for this session. */
final class PersonnelChangeAccess {
    private PersonnelChangeAccess() {}

    static final String VIEW = "lifecycle.view";
    static final String PROFILE = "employee.view";
    static final String PROTECTED = "employee.view_protected";
    static final String CREATE = "personnel_change.create";
    static final String UPDATE = "personnel_change.update_draft";
    static final String WRITE_PROTECTED = "employee.update_protected";

    static Access reader(Access actor) {
        if (!has(actor, VIEW) || !has(actor, PROFILE)) throw AuthorizationService.denied();
        return actor;
    }

    static boolean has(Access actor, String permission) {
        return actor.grants().stream().anyMatch(g -> g.permission().equals(permission) && g.scope() != DataScopeType.SELF);
    }

    static MapSqlParameterSource parameters(Access actor) {
        return new MapSqlParameterSource("today",actor.date())
                .addValue("actorTeam",actor.teamId(), Types.BIGINT)
                .addValue("actorDepartment",actor.departmentId(), Types.BIGINT);
    }

    // Arguments are internal SQL aliases only. A SELF grant never supplies unit access.
    static String unitScope(Access actor, String permission, String department, String team) {
        if (actor.hasOrganization(permission)) return "true";
        boolean byTeam = actor.grants().stream().anyMatch(g -> g.permission().equals(permission)
                && g.scope() == DataScopeType.TEAM);
        boolean byDepartment = actor.grants().stream().anyMatch(g -> g.permission().equals(permission)
                && g.scope() == DataScopeType.DEPARTMENT);
        return "(" + (byTeam ? team + "=:actorTeam" : "false") + " or "
                + (byDepartment ? department + "=:actorDepartment" : "false") + ")";
    }

    static String scope(Access actor, String permission, String alias) {
        return unitScope(actor, permission, alias + ".department_id", alias + ".team_id");
    }

    static String visible(Access actor) {
        return scope(actor, VIEW, "c") + " and " + scope(actor, PROFILE, "c") + " and "
                + guarded(actor, PROTECTED);
    }

    static String guarded(Access actor, String permission) {
        return "(" + scope(actor, permission, "c") + """
                 or (c.management_level is distinct from 'CEO' and not exists(
                     select 1 from manager_assignments h join departments hd on hd.id=h.department_id
                     where h.manager_id=e.id and hd.is_hr_department and h.effective_period @> :today)))
                """;
    }

    static boolean covers(Access actor, String permission, Long department, Long team) {
        return actor.covers(permission, null, new Location(team, department));
    }

    // A single grant must cover both ends of a move, including a combined plan.
    static boolean coversMove(Access actor, String permission, Assignment source, long department, long team) {
        return moveGrant(actor,permission,source,department,team) != null;
    }

    static Grant moveGrant(Access actor, String permission, Assignment source, long department, long team) {
        return actor.grants().stream().filter(g -> g.permission().equals(permission) && switch (g.scope()) {
            case ORGANIZATION -> true;
            case DEPARTMENT -> source.departmentId() != null && source.departmentId().equals(actor.departmentId())
                    && source.departmentId() == department;
            case TEAM -> source.teamId() != null && source.teamId().equals(actor.teamId()) && source.teamId() == team;
            case SELF -> false;
        }).findFirst().orElse(null);
    }
}
