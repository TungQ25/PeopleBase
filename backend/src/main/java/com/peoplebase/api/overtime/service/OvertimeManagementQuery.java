package com.peoplebase.api.overtime.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.organization.entity.EmployeeAssignment;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.overtime.dto.OvertimeQueryDtos.*;
import com.peoplebase.api.worktasks.WorkTask;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class OvertimeManagementQuery {
    private final AuthorizationService auth;
    private final OvertimeApprovalAuthority authority;
    private final OvertimeWorkflowService workflow;
    private final JdbcTemplate jdbc;
    private final EntityManager em;

    private record Candidate(long employee, long requester, Summary summary, List<LocalDate> dates, Totals monthly,
                             Instant submittedAt) {}
    private record Scope(long employee, List<LocalDate> dates) {}

    public List<WorkTask> pendingApprovals(Access actor) {
        var filter = new ManagementFilter(null,null,null,null,null,null,null,null);
        return candidates(null,filter,true).stream().filter(candidate -> {
            var row = candidate.summary();
            return visible(actor,new Scope(candidate.employee(),candidate.dates()))
                    && workflow.canReview(actor,candidate.employee(),row.id(),candidate.requester(),row.status(),candidate.dates());
        }).map(candidate -> {
            var row = candidate.summary();
            var employee = label(actor,candidate.employee());
            return new WorkTask(WorkTask.Kind.OVERTIME,row.id(),row.requestCode(),
                    new WorkTask.Person(employee.id(),employee.name(),employee.code()),"OVERTIME_REVIEW",
                    candidate.submittedAt(),row.firstDate(),row.lastDate(),null,row.requestedSeconds());
        }).toList();
    }

    public ManagementPage list(ManagementFilter filter,boolean queue,String username) {
        var actor = viewer(username);
        boolean queueAvailable = actor.has("overtime.approve");
        if (queue && !queueAvailable) throw AuthorizationService.denied();
        var month = filter.month()==null ? YearMonth.from(actor.date()) : filter.month();
        if (month.getYear()<1 || month.getYear()>9999) throw new BusinessRuleException("Tháng tăng ca không hợp lệ.");
        var term = normalized(filter.search());
        int limit = filter.limit()==null ? 20 : filter.limit();
        var people = new HashMap<Long,EmployeeLabel>();
        var visibility = new HashMap<Scope,Boolean>();
        var departments = new TreeMap<Long,Department>();
        var items = new ArrayList<ManagementRow>();
        var totals = new Totals(BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,0);
        Long next = null;
        int matching = 0;
        for (var candidate : candidates(month,filter,queue)) {
            var scope = new Scope(candidate.employee(),candidate.dates());
            if (!visibility.computeIfAbsent(scope,key -> visible(actor,key))) continue;
            var row = candidate.summary();
            boolean review = workflow.canReview(actor,candidate.employee(),row.id(),candidate.requester(),row.status(),candidate.dates());
            if (queue && !review) continue;
            var person = people.computeIfAbsent(candidate.employee(),id -> label(actor,id));
            if (person.department()!=null) departments.put(person.department().id(),person.department());
            if (filter.departmentId()!=null && (person.department()==null || person.department().id()!=filter.departmentId())) continue;
            if (!normalized(row.requestCode()).contains(term) && !normalized(person.code()).contains(term)
                    && !normalized(person.name()).contains(term)) continue;
            totals = add(totals,candidate.monthly());
            matching++;
            if (filter.beforeId()!=null && row.id()>=filter.beforeId()) continue;
            if (items.size()<limit) items.add(new ManagementRow(person,row,review));
            else if (next==null) next=items.getLast().request().id();
        }
        return new ManagementPage(month,totals,departments.values().stream().sorted(Comparator.comparing(Department::name)).toList(),
                queueAvailable,items,next,matching);
    }

    private List<Candidate> candidates(YearMonth month,ManagementFilter filter,boolean queue) {
        var status = queue || filter.status()==Status.PENDING_APPROVAL ? "PENDING" : Objects.toString(filter.status(),null);
        return jdbc.query("""
                with input as (select cast(? as date) first_day,cast(? as date) last_day,cast(? as text) confirmation,
                                      cast(? as text) compensation,cast(? as text) status)
                select w.id,w.request_code,w.status,w.version,w.requester_id,w.submitted_at,o.employee_id,
                    min(d.work_date) first_date,max(d.work_date) last_date,count(*) details,
                    array_agg(distinct d.work_date order by d.work_date) dates,
                    count(v.id) confirmed,count(*) filter(where t.effective_status='OVERDUE_CONFIRMATION') overdue,
                    sum(v.confirmed_seconds) confirmed_seconds,sum(duration.requested) requested_seconds,
                    sum(duration.approved) approved_seconds,
                    coalesce(sum(duration.requested) filter(where f.matches),0) month_requested,
                    coalesce(sum(duration.approved) filter(where f.matches and w.status in ('APPROVED','COMPLETED')),0) month_approved,
                    coalesce(sum(v.confirmed_seconds) filter(where f.matches and w.status in ('APPROVED','COMPLETED')),0) month_confirmed,
                    count(*) filter(where f.matches and w.status='APPROVED' and d.approved_span is not null and v.id is null) month_pending
                from input i cross join overtime_requests o
                join workflow_requests w on w.id=o.request_id
                join overtime_request_details d on d.request_id=w.id
                left join overtime_confirmation_deadlines t on t.detail_id=d.id
                left join overtime_confirmation_versions v on v.detail_id=d.id and v.version_no=d.current_confirmation_no
                cross join lateral (
                    select extract(epoch from upper(d.requested_span)-lower(d.requested_span)) requested,
                           extract(epoch from upper(d.approved_span)-lower(d.approved_span)) approved
                ) duration
                cross join lateral (
                    select (i.first_day is null or d.work_date between i.first_day and i.last_day)
                        and (i.confirmation is null or coalesce(v.outcome_status,t.effective_status)=i.confirmation)
                        and (i.compensation is null or coalesce(v.compensation_outcome,d.compensation_type)=i.compensation) matches
                ) f
                where (i.status is null or w.status=i.status)
                    and (i.first_day is null or exists(select 1 from overtime_request_details x
                        where x.request_id=w.id and x.work_date between i.first_day and i.last_day))
                group by w.id,o.employee_id having bool_or(f.matches)
                order by w.id desc
                """,(r,n) -> {
            var dates = Arrays.stream((java.sql.Date[])r.getArray("dates").getArray()).map(java.sql.Date::toLocalDate).toList();
            var summary = new Summary(r.getLong("id"),r.getString("request_code"),
                    "PENDING".equals(r.getString("status")) ? "PENDING_APPROVAL" : r.getString("status"),
                    r.getLong("version"),r.getObject("first_date",LocalDate.class),r.getObject("last_date",LocalDate.class),
                    r.getInt("details"),r.getInt("confirmed"),r.getInt("overdue"),r.getBigDecimal("confirmed_seconds"),
                    r.getBigDecimal("requested_seconds"),r.getBigDecimal("approved_seconds"),false);
            return new Candidate(r.getLong("employee_id"),r.getLong("requester_id"),summary,dates,
                    new Totals(r.getBigDecimal("month_requested"),r.getBigDecimal("month_approved"),
                            r.getBigDecimal("month_confirmed"),r.getInt("month_pending")),
                    r.getTimestamp("submitted_at")==null ? null : r.getTimestamp("submitted_at").toInstant());
        },month==null ? null : month.atDay(1),month==null ? null : month.atEndOfMonth(),Objects.toString(filter.confirmation(),null),
                Objects.toString(filter.compensation(),null),status);
    }

    Access viewer(String username) {
        var actor = auth.access(username).withoutSelfGrants();
        if (!actor.has("overtime.view")) throw AuthorizationService.denied();
        return actor;
    }

    private boolean visible(Access actor,Scope scope) {
        try {
            authority.view(actor,scope.employee(),scope.dates());
            return true;
        } catch (AccessDeniedException denied) {
            return false;
        }
    }

    EmployeeLabel label(Access actor,long employee) {
        if (!auth.canEmployee(actor,"employee.view","employee.view_protected",employee,actor.date()))
            return new EmployeeLabel(employee,null,null,null);
        return jdbc.queryForObject("""
                select e.employee_code,concat_ws(' ',e.first_name,e.last_name),d.id,d.name
                from employees e left join employee_assignments a on a.employee_id=e.id and a.effective_period @> cast(? as date)
                left join departments d on d.id=a.department_id where e.id=?
                """,(r,n) -> new EmployeeLabel(employee,r.getString(1),r.getString(2),
                r.getObject(3,Long.class)==null ? null : new Department(r.getLong(3),r.getString(4))),actor.date(),employee);
    }

    public List<EmployeeLabel> targets(String search,String username) {
        var actor = viewer(username);
        if (!actor.has("overtime.create_for_others") || !actor.has("employee.view")) throw AuthorizationService.denied();
        var cb = em.getCriteriaBuilder();
        var query = cb.createTupleQuery();
        var employee = query.from(Employee.class);
        var id = employee.<Long>get("id");
        var code = employee.<String>get("employeeCode");
        var name = cb.concat(cb.concat(employee.<String>get("firstName")," "),employee.<String>get("lastName"));
        var placement = query.subquery(Long.class);
        var assignment = placement.from(EmployeeAssignment.class);
        placement.select(assignment.get("id")).where(cb.equal(assignment.get("employee"),employee),
                cb.lessThanOrEqualTo(assignment.get("effectiveFrom"),actor.date()),
                cb.or(cb.isNull(assignment.get("effectiveTo")),cb.greaterThan(assignment.get("effectiveTo"),actor.date())),
                cb.notEqual(assignment.get("managementLevel"),ManagementLevel.CEO));
        query.multiselect(id,code,name).where(
                auth.employeeScope(actor,"overtime.create_for_others","overtime.request_protected").toPredicate(employee,query,cb),
                auth.employeeScope(actor,"employee.view","employee.view_protected").toPredicate(employee,query,cb),
                actor.employeeId()==null ? cb.conjunction() : cb.notEqual(id,actor.employeeId()),
                cb.equal(employee.get("status"),EmployeeStatus.ACTIVE),cb.isNull(employee.get("onboardingClosedAt")),
                cb.lessThanOrEqualTo(employee.get("actualJoinDate"),actor.date()),
                cb.notEqual(employee.get("employeeType").get("code"),"CONTRACTOR"),cb.exists(placement)
        ).orderBy(cb.asc(name),cb.asc(id));
        var term = normalized(search);
        try (var rows = em.createQuery(query).getResultStream()) {
            return rows.map(row -> new EmployeeLabel(row.get(id),row.get(code),row.get(name),null))
                    .filter(person -> normalized(person.name()).contains(term) || normalized(person.code()).contains(term))
                    .limit(25).toList();
        }
    }

    static String normalized(String value) {
        return Normalizer.normalize(Objects.toString(value,"").strip(),Normalizer.Form.NFD)
                .replaceAll("\\p{M}","").toLowerCase(Locale.ROOT).replace('đ','d');
    }

    private static Totals add(Totals left,Totals right) {
        return new Totals(left.requestedSeconds().add(right.requestedSeconds()),
                left.approvedSeconds().add(right.approvedSeconds()),left.confirmedSeconds().add(right.confirmedSeconds()),
                left.pendingConfirmation()+right.pendingConfirmation());
    }
}
