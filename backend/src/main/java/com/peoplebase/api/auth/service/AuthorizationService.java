package com.peoplebase.api.auth.service;

import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.enums.AccountStatus;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.enums.DataScopeType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.organization.entity.EmployeeAssignment;
import com.peoplebase.api.organization.entity.ManagerAssignment;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.organization.repository.EmployeeAssignmentRepository;
import com.peoplebase.api.organization.repository.ManagerAssignmentRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuthorizationService {

    public static final String HR_MANAGER = "HR_MANAGER";

    private final UserAccountRepository accounts;
    private final EmployeeAssignmentRepository assignments;
    private final ManagerAssignmentRepository appointments;
    private final EmployeeIdentityService calendar;
    private final EntityManager em;

    public Access access(String username) {
        return accessAt(username, Instant.now());
    }

    // Policy-writing commands use this only after checking the actor's live authority.
    Access accessAt(String username, Instant effectiveTime) {
        LocalDate date = calendar.authorizationDate(effectiveTime);
        UserAccount account = accounts.findByUsernameIgnoreCase(username).orElseThrow(AuthorizationService::denied);
        if (account.getStatus() != AccountStatus.ACTIVE) throw denied();

        if (account.getAccountType() == AccountType.SYSTEM_OWNER) {
            var grants = em.createQuery("select p.code from Permission p where p.active = true", String.class)
                    .getResultList().stream().map(code -> new Grant(code, DataScopeType.ORGANIZATION, "SYSTEM_OWNER")).toList();
            return new Access(account.getId(), null, true, date, null, null, null, null, List.of(), grants);
        }

        Employee employee = account.getEmployee();
        if (employee == null || !employee.canHaveAccount()) throw denied();
        Long employeeId = employee.getId();
        EmployeeAssignment assignment = assignments.findEffective(employeeId, date).orElse(null);
        ManagementLevel level = assignment == null ? null : assignment.getManagementLevel();
        boolean employed = employedOn(employee, date);
        ManagerAssignment appointment = employed && employee.getStatus() == EmployeeStatus.ACTIVE
                ? appointments.findEffectiveForManager(employeeId, date).orElse(null) : null;
        Long team = appointment == null || appointment.getTeam() == null ? null : appointment.getTeam().getId();
        Long department = appointment == null || appointment.getDepartment() == null ? null : appointment.getDepartment().getId();
        Long teamDepartment = team == null ? null : appointment.getTeam().getDepartment().getId();
        Long hrAppointmentId = department != null && appointment.getDepartment().isHrDepartment() ? appointment.getId() : null;
        List<Grant> grants = new ArrayList<>();
        if (level != null) {
            em.createQuery("""
                    select p.code, m.scope from ManagementLevelPermission m join m.permission p
                    where m.managementLevel = :level and p.active = true
                    """, Object[].class).setParameter("level", level).getResultList()
                    .forEach(row -> grants.add(new Grant((String) row[0], (DataScopeType) row[1], level.name())));
        }

        if (employee.getStatus()==EmployeeStatus.TEMPORARILY_INACTIVE) {
            var personal=grants.stream().filter(g -> g.scope()==DataScopeType.SELF
                    && g.permission().equals("employee.view_self")).toList();
            return new Access(account.getId(),employeeId,false,date,level,null,null,null,List.of(),personal);
        }
        var roles = em.createQuery("""
                select r from AccountRole a join a.role r left join a.hrAppointment binding
                where a.account = :account and r.active = true and a.validFrom <= :now
                and (a.validTo is null or a.validTo > :now)
                and (r.code <> :hrManager or binding.id = :hrAppointmentId)
                order by r.code
                """, com.peoplebase.api.auth.entity.Role.class).setParameter("account", account)
                .setParameter("now", effectiveTime).setParameter("hrManager", HR_MANAGER)
                .setParameter("hrAppointmentId", hrAppointmentId).getResultList();
        if (!roles.isEmpty()) {
            em.createQuery("""
                    select p.code, r.defaultScope, r.code from RolePermission rp
                    join rp.permission p join rp.role r where r in :roles and p.active = true
                    """, Object[].class).setParameter("roles", roles).getResultList()
                    .forEach(row -> grants.add(new Grant((String) row[0], (DataScopeType) row[1], (String) row[2])));
        }
        List<Grant> eligible = grants.stream().filter(grant -> switch (grant.scope()) {
            case SELF -> true;
            case TEAM -> team != null;
            case DEPARTMENT -> department != null;
            case ORGANIZATION -> employed;
        }).toList();
        return new Access(account.getId(), employeeId, false, date, level, team, department, teamDepartment,
                roles.stream().map(com.peoplebase.api.auth.entity.Role::getCode).toList(), eligible);
    }

    public void requireOrganization(Access access, String permission) {
        if (!access.hasOrganization(permission)) throw denied();
    }

    public void requireEmployee(Access access, String permission, String protectedPermission, Employee employee) {
        if (!canEmployee(access, permission, protectedPermission, employee.getId(), access.date())) throw denied();
    }

    /** The actor's grant must be effective now, and the target record must belong to that scope at the resource date. */
    public boolean canEmployee(Access access, String permission, String protectedPermission, Long employeeId, LocalDate resourceDate) {
        return access.has(permission) && employeeAccess(access, employeeId, resourceDate).allows(permission, protectedPermission);
    }

    public EmployeeAccess employeeAccess(Access access, Long employeeId, LocalDate resourceDate) {
        boolean protectedTarget = protectedEmployees(resourceDate).contains(employeeId)
                || (!resourceDate.equals(access.date()) && protectedEmployees(access.date()).contains(employeeId));
        return new EmployeeAccess(access, employeeId, location(employeeId, resourceDate), protectedTarget);
    }

    public boolean canSelf(Access access, String permission, Long employeeId) {
        return Objects.equals(access.employeeId(), employeeId)
                && access.grants().stream().anyMatch(g -> g.permission().equals(permission) && g.scope() == DataScopeType.SELF);
    }

    public List<Long> protectedEmployees(LocalDate date) {
        Set<Long> protectedIds = new LinkedHashSet<>(appointments.findEffectiveHrHeads(date));
        assignments.findEffectiveByLevel(ManagementLevel.CEO, date)
                .ifPresent(a -> protectedIds.add(a.getEmployee().getId()));
        return List.copyOf(protectedIds);
    }

    Optional<ManagerAssignment> hrHeadAppointment(Long employeeId, LocalDate date) {
        return appointments.findEffectiveHrHeadAppointment(employeeId, date);
    }

    public Specification<Employee> employeeScope(Access access, String permission, String protectedPermission) {
        List<Long> protectedIds = protectedEmployees(access.date());
        return (employee, query, cb) -> employeeScope(access, permission, protectedPermission, protectedIds, access.date(), employee, query, cb);
    }

    public Specification<Employee> employeeScope(Access access, String permission, String protectedPermission, LocalDate resourceDate) {
        if (resourceDate.equals(access.date())) return employeeScope(access, permission, protectedPermission);
        Set<Long> protectedIds = new LinkedHashSet<>(protectedEmployees(access.date()));
        protectedIds.addAll(protectedEmployees(resourceDate));
        return (employee, query, cb) -> employeeScope(access, permission, protectedPermission,
                List.copyOf(protectedIds), resourceDate, employee, query, cb);
    }

    Specification<UserAccount> visibleAccounts(Access access, List<Long> protectedIds) {
        return (account, query, cb) -> {
            From<UserAccount, Employee> employee = account.join("employee", JoinType.LEFT);
            Predicate visibleMember = cb.and(cb.isNotNull(employee.get("id")),
                    employeeScope(access, "account.view", "account.manage_protected", protectedIds, access.date(), employee, query, cb));
            return access.owner()
                    ? cb.or(visibleMember, cb.equal(account.get("accountType"), AccountType.SYSTEM_OWNER))
                    : visibleMember;
        };
    }

    Map<Long, Location> locationsInScope(Access access) {
        if (access.teamId() == null && access.departmentId() == null) return Map.of();
        Map<Long, Location> locations = new HashMap<>();
        for (var unit : assignments.findEffectiveUnits(access.teamId(), access.departmentId(), access.date())) {
            locations.put(unit.getEmployeeId(), new Location(unit.getTeamId(), unit.getDepartmentId()));
        }
        return locations;
    }

    private Predicate employeeScope(Access access, String permission, String protectedPermission, List<Long> protectedIds, LocalDate resourceDate,
                                    From<?, Employee> employee, CriteriaQuery<?> query, CriteriaBuilder cb) {
        List<Predicate> base = new ArrayList<>();
        List<Predicate> guarded = new ArrayList<>();
        for (Grant grant : access.grants()) {
            boolean forAction = grant.permission().equals(permission);
            if (!forAction && !grant.permission().equals(protectedPermission)) continue;
            Predicate covered = switch (grant.scope()) {
                case ORGANIZATION -> cb.conjunction();
                case SELF -> cb.equal(employee.get("id"), access.employeeId());
                case TEAM, DEPARTMENT -> {
                    boolean team = grant.scope() == DataScopeType.TEAM;
                    // Each source contributes the unit predicate of its own grant.
                    var unit = query.subquery(Long.class);
                    var row = unit.from(EmployeeAssignment.class);
                    unit.select(row.get("id")).where(cb.equal(row.get("employee"), employee),
                            cb.lessThanOrEqualTo(row.get("effectiveFrom"), resourceDate),
                            cb.or(cb.isNull(row.get("effectiveTo")), cb.greaterThan(row.get("effectiveTo"), resourceDate)),
                            cb.equal(row.get(team ? "team" : "department").get("id"), team ? access.teamId() : access.departmentId()));
                    yield cb.exists(unit);
                }
            };
            (forAction ? base : guarded).add(covered);
        }
        Predicate ordinary = protectedIds.isEmpty() ? cb.conjunction() : cb.not(employee.get("id").in(protectedIds));
        return cb.and(cb.or(base.toArray(Predicate[]::new)), cb.or(ordinary, cb.or(guarded.toArray(Predicate[]::new))));
    }

    private Location location(Long id, LocalDate date) {
        return assignments.findEffective(id, date).map(a -> new Location(
                a.getTeam() == null ? null : a.getTeam().getId(),
                a.getDepartment() == null ? null : a.getDepartment().getId())).orElse(new Location(null, null));
    }

    private boolean employedOn(Employee employee, LocalDate date) {
        return employee.getActualJoinDate() != null && !date.isBefore(employee.getActualJoinDate())
                && (employee.getTerminationDate() == null || !date.isAfter(employee.getTerminationDate()));
    }

    public static AccessDeniedException denied() {
        return new AccessDeniedException("Quyền và phạm vi hiện hành không bao phủ thao tác.");
    }

    public record Grant(String permission, DataScopeType scope, String source) {
    }

    public record Location(Long teamId, Long departmentId) {
    }

    public record EmployeeAccess(Access actor, Long employeeId, Location location, boolean protectedTarget) {

        public boolean allows(String permission, String protectedPermission) {
            return actor.covers(permission, employeeId, location) && (!protectedTarget
                    || protectedPermission != null && actor.covers(protectedPermission, employeeId, location));
        }
    }

    public record Access(Long accountId, Long employeeId, boolean owner, LocalDate date, ManagementLevel level,
                         Long teamId, Long departmentId, Long teamDepartmentId, List<String> roles, List<Grant> grants) {

        public Access withoutSelfGrants() {
            return new Access(accountId, employeeId, owner, date, level, teamId, departmentId, teamDepartmentId, roles,
                    grants.stream().filter(g -> g.scope() != DataScopeType.SELF).toList());
        }

        public boolean has(String permission) {
            return grants.stream().anyMatch(grant -> grant.permission().equals(permission));
        }

        public boolean hasOrganization(String permission) {
            return grants.stream().anyMatch(g -> g.permission().equals(permission) && g.scope() == DataScopeType.ORGANIZATION);
        }

        public boolean covers(String permission, Long targetEmployee, Location location) {
            return grants.stream().filter(grant -> grant.permission().equals(permission)).anyMatch(grant -> switch (grant.scope()) {
                case SELF -> employeeId != null && employeeId.equals(targetEmployee);
                case TEAM -> teamId != null && teamId.equals(location.teamId());
                case DEPARTMENT -> departmentId != null && departmentId.equals(location.departmentId());
                case ORGANIZATION -> true;
            });
        }
    }
}
