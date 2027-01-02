package com.peoplebase.api.leave.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.employee.service.EmployeeIdentityService.BusinessDateContext;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.leave.dto.LeaveQueryDtos.*;
import com.peoplebase.api.leave.dto.LeaveRequestDtos.Type;
import com.peoplebase.api.leave.dto.LeaveRequestDtos.Unit;
import com.peoplebase.api.leave.repository.CompensatoryJournal;
import com.peoplebase.api.worktasks.WorkTask;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Predicate;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
public class LeaveQueryService {
    private final com.peoplebase.api.performance.service.KPIEvidenceReferenceSql kpiReferences;
    private final JdbcTemplate jdbc;
    private final AuthorizationService auth;
    private final LeavePolicyGuard guard;
    private final CompensatoryJournal compensatory;
    private final LeaveWorkflowService workflow;
    private final LeaveBalanceService balances;
    private final EntityManager em;

    private record Row(long employee, Summary summary, String reason, List<LocalDate> dates, Instant createdAt,
                       List<Unit> units, String personalStatus, String cancellationStatus) {}
    private record VisiblePage(List<Row> rows, Long nextBeforeId) {}

    public Reconciliation reconciliation(long employee,long id,String username) {
        var history=detail(employee,id,username); // Includes current and historical resource-date scope and protected target.
        var actor=auth.access(username);
        var time=guard.businessTime();
        var attendance=actor.withoutSelfGrants();
        boolean canCorrect="APPROVED".equals(history.request().status()) && history.steps().isEmpty()
                && !Objects.equals(actor.employeeId(),employee) && actor.hasOrganization("leave.correct_request")
                && auth.canEmployee(actor,"leave.correct_request","leave.approve_protected",employee,time.date());
        boolean consumed=canCorrect && workflow.consumptionBlocker(id)!=null;
        var slots=jdbc.query("""
                select l.scheduled_shift_id,l.work_date,l.slot,l.correction_revision,c.id correction_id,
                  e.actual_join_date is null or l.work_date<e.actual_join_date or e.onboarding_closed_at is not null before_join,
                  e.termination_date is not null and l.work_date>e.termination_date after_termination,
                  exists(select from leave_resignation_exceptions x where x.request_id=l.request_id
                    and x.scheduled_shift_id=l.scheduled_shift_id) after_lwd,
                  exists(select from employee_status_periods p where p.employee_id=l.employee_id
                    and p.status='TEMPORARILY_INACTIVE' and daterange(p.effective_from,p.effective_to,'[)') @> l.work_date)
                  or exists(select from temporary_inactive_requests t join workflow_requests w on w.id=t.request_id
                    where t.target_employee_id=l.employee_id and w.status in ('APPROVED','APPLIED','COMPLETED')
                      and l.work_date between t.start_date and coalesce(t.actual_end_date,t.end_date)) inactive,
                  exists(select from payroll_source_references where leave_request_id=l.request_id)
                    or %s downstream,
                  exists(select from scheduled_shifts s join attendance_cycle_schedules cs on cs.schedule_id=s.schedule_id
                      and cs.effective_period @> l.work_date join attendance_periods p on p.cycle_id=cs.cycle_id
                    where s.id=l.scheduled_shift_id and p.period_span @> l.work_date and p.state='FINALIZED') sealed,
                  lower(l.leave_span) started_at,period.id as period_id,period.state as period_state,actual.presence
                from leave_workflow_slots l join employees e on e.id=l.employee_id left join current_schedule_source_corrections c
                  on c.employee_id=l.employee_id and c.work_date=l.work_date
                left join lateral (select p.id,p.state from scheduled_shifts s
                    join attendance_cycle_schedules cs on cs.schedule_id=s.schedule_id and cs.effective_period @> l.work_date
                    join attendance_periods p on p.cycle_id=cs.cycle_id and p.period_span @> l.work_date
                    where s.id=l.scheduled_shift_id order by (p.state='FINALIZED') desc,p.id desc limit 1) period on true
                left join lateral (select r.presence from attendance_results r where r.scheduled_shift_id=l.scheduled_shift_id
                    order by r.revision_no desc limit 1) actual on true
                where l.request_id=? order by l.work_date,l.slot
                """.formatted(kpiReferences.leave("l.request_id")),(r,n)->{
            var blockers=new ArrayList<String>();
            if(r.getBoolean("before_join")) blockers.add("EMPLOYMENT_CONTEXT_INVALID");
            if(r.getBoolean("after_termination")) blockers.add("AFTER_TERMINATION");
            if(r.getBoolean("after_lwd")) blockers.add("AFTER_APPROVED_LWD");
            if(r.getBoolean("inactive")) blockers.add("TEMPORARILY_INACTIVE");
            if(r.getObject("correction_id")!=null) blockers.add("SCHEDULE_SOURCE_REQUIRES_RECONCILIATION");
            if(r.getBoolean("downstream")) blockers.add("DOWNSTREAM_CORRECTION_REQUIRED");
            if(r.getBoolean("sealed")) blockers.add("ATTENDANCE_REOPEN_REQUIRED");
            if(consumed && blockers.isEmpty()) blockers.add("LINKED_RESULT_REQUIRES_REVIEW");
            var date=r.getObject(2,LocalDate.class);
            boolean allowed=canCorrect && blockers.isEmpty() && !r.getTimestamp("started_at").toInstant().isAfter(time.checkedAt())
                    && auth.canEmployee(actor,"leave.correct_request","leave.approve_protected",employee,date);
            boolean showAttendance=auth.canEmployee(attendance,"attendance.view","attendance.view_protected",employee,time.date())
                    && auth.canEmployee(attendance,"attendance.view","attendance.view_protected",employee,date);
            return new ReconciliationSlot(r.getLong(1),date,Unit.valueOf(r.getString(3)),
                    r.getLong(4),r.getObject(5,Long.class),List.copyOf(blockers),allowed,
                    showAttendance?r.getObject("period_id",Long.class):null,showAttendance?r.getString("period_state"):null,
                    showAttendance?r.getString("presence"):null);
        },id);
        return jdbc.queryForObject("select status,actual_join_date,termination_date from employees where id=?",
                (r,n)->new Reconciliation(id,r.getString(1),r.getObject(2,LocalDate.class),r.getObject(3,LocalDate.class),time.date(),slots),employee);
    }

    private Access viewer(String username, long employee) {
        var actor = auth.access(username);
        if (!allowed(actor,employee,actor.date())) throw AuthorizationService.denied();
        return actor;
    }

    private boolean allowed(Access actor, long employee, LocalDate date) {
        return auth.canEmployee(actor,"leave.view","leave.view_protected",employee,date);
    }

    public Page list(long employee, Filter filter, String username) {
        var actor = viewer(username,employee);
        var page = visiblePage(employee,filter,actor,row -> true);
        return new Page(page.rows().stream().map(Row::summary).toList(),page.nextBeforeId());
    }

    public ManagementPage management(ManagementFilter filter, String username) {
        var actor = managementViewer(username);
        if (filter.from()!=null && filter.to()!=null && filter.from().isAfter(filter.to()))
            throw new BusinessRuleException("Ngày bắt đầu phải trước hoặc bằng ngày kết thúc.");
        var dates = new Filter(filter.from(),filter.to(),filter.leaveType(),null,null,null);
        var term = searchText(Objects.toString(filter.search(),"").strip());
        int limit = filter.limit()==null ? 20 : filter.limit();
        long visible=0, managers=0, hr=0, approved=0, closed=0;
        var departments = new TreeMap<Long,Department>();
        var people = new HashMap<Long,EmployeeLabel>();
        var scope = new HashMap<Long,Map<LocalDate,Boolean>>();
        var items = new ArrayList<ManagementRow>();
        Long cursor = null, next = null;
        while (true) {
            var batch = rows(null,dates,cursor,null,100);
            for (var row : batch) {
                cursor = row.summary().id();
                var checked = scope.computeIfAbsent(row.employee(),ignored -> new HashMap<>());
                if (!checked.computeIfAbsent(actor.date(),day -> allowed(actor,row.employee(),day))
                        || !row.dates().stream().allMatch(d -> checked.computeIfAbsent(d,day -> allowed(actor,row.employee(),day)))) continue;
                var person = people.computeIfAbsent(row.employee(),id -> label(actor,id));
                if (person.department()!=null) departments.put(person.department().id(),person.department());
                if (filter.departmentId()!=null && (person.department()==null || person.department().id()!=filter.departmentId())) continue;
                var status = row.summary().status();
                if (filter.status()!=null && !(filter.status()==PersonalStatus.PENDING && status.startsWith("PENDING"))
                        && !status.equals(filter.status().name())) continue;
                if (!term.isEmpty() && !matches(row,null,term)
                        && !searchText(Objects.toString(person.code(),"")).contains(term)
                        && !searchText(Objects.toString(person.name(),"")).contains(term)) continue;
                visible++;
                switch (status) {
                    case "PENDING_MANAGER_APPROVAL" -> managers++;
                    case "PENDING_HR_APPROVAL" -> hr++;
                    case "APPROVED" -> approved++;
                    case "REJECTED", "CANCELLED" -> closed++;
                }
                if (filter.beforeId()!=null && cursor>=filter.beforeId()) continue;
                if (items.size()<limit) items.add(new ManagementRow(person,row.summary(),row.units(),row.cancellationStatus()));
                else if (next==null) next=items.getLast().request().id();
            }
            if (batch.size()<100) break;
        }
        return new ManagementPage(items,next,new ManagementCounts(visible,managers,hr,approved,closed),
                departments.values().stream().sorted(Comparator.comparing(Department::name)).toList());
    }

    public List<EmployeeLabel> draftTargets(String search, String username) {
        var actor = managementViewer(username);
        if (!actor.has("leave.create_for_others")) throw AuthorizationService.denied();
        var cb = em.getCriteriaBuilder();
        var query = cb.createTupleQuery();
        var employee = query.from(Employee.class);
        var id = employee.<Long>get("id");
        var code = employee.<String>get("employeeCode");
        var first = employee.<String>get("firstName");
        var last = employee.<String>get("lastName");
        query.multiselect(id,code,first,last).where(
                auth.employeeScope(actor,"leave.create_for_others","leave.request_protected").toPredicate(employee,query,cb),
                auth.employeeScope(actor,"leave.view","leave.view_protected").toPredicate(employee,query,cb),
                auth.employeeScope(actor,"employee.view","employee.view_protected").toPredicate(employee,query,cb),
                actor.employeeId()==null ? cb.conjunction() : cb.notEqual(id,actor.employeeId())
        ).orderBy(cb.asc(first),cb.asc(last),cb.asc(id));
        var term = searchText(search.strip());
        try (var rows = em.createQuery(query).getResultStream()) {
            return rows.map(row -> new EmployeeLabel(row.get(id),row.get(code),row.get(first)+" "+row.get(last),null))
                    .filter(person -> searchText(person.code()).contains(term) || searchText(person.name()).contains(term)).limit(25).toList();
        }
    }

    private Access managementViewer(String username) {
        var actor = auth.access(username).withoutSelfGrants();
        if (!actor.has("leave.view")) throw AuthorizationService.denied();
        return actor;
    }

    private EmployeeLabel label(Access actor,long employee) {
        if (!auth.canEmployee(actor,"employee.view","employee.view_protected",employee,actor.date()))
            return new EmployeeLabel(employee,null,null,null);
        return jdbc.queryForObject("""
                select e.employee_code,concat_ws(' ',e.first_name,e.last_name),d.id,d.name
                from employees e left join employee_assignments a on a.employee_id=e.id and a.effective_period @> cast(? as date)
                left join departments d on d.id=a.department_id where e.id=?
                """,(r,n) -> new EmployeeLabel(employee,r.getString(1),r.getString(2),
                r.getObject(3,Long.class)==null ? null : new Department(r.getLong(3),r.getString(4))),actor.date(),employee);
    }

    public PersonalPage personal(PersonalFilter filter, String username) {
        var actor = auth.access(username);
        Long employee = actor.employeeId();
        if (employee == null || !auth.canSelf(actor,"leave.view",employee)) throw AuthorizationService.denied();
        var term = searchText(Objects.toString(filter.search(),"").strip());
        var dates = new Filter(filter.from(),filter.to(),filter.leaveType(),null,filter.beforeId(),filter.limit());
        var page = visiblePage(employee,dates,actor,row -> matches(row,filter.status(),term));
        return new PersonalPage(page.rows().stream().map(row -> {
            var request = row.summary();
            return new PersonalRequest(request.id(),request.requestCode(),request.leaveType(),row.personalStatus(),
                    request.firstDate(),request.lastDate(),request.requestedDays(),row.reason(),row.createdAt(),
                    row.units(),row.cancellationStatus());
        }).toList(),page.nextBeforeId(),guard.businessTime().timezone());
    }

    private boolean matches(Row row, PersonalStatus status, String term) {
        if (status != null) {
            boolean included = switch (status) {
                case PENDING -> row.personalStatus().startsWith("PENDING");
                case PENDING_CANCELLATION_APPROVAL -> status.name().equals(row.cancellationStatus());
                default -> status.name().equals(row.personalStatus());
            };
            if (!included) return false;
        }
        var summary = row.summary();
        return term.isEmpty() || searchText(summary.requestCode()).contains(term) || Long.toString(summary.id()).equals(term)
                || searchText(summary.leaveType().name()).contains(term)
                || switch (summary.leaveType()) {
                    case ANNUAL_LEAVE -> "phep nam".contains(term);
                    case COMPENSATORY_LEAVE -> "nghi bu".contains(term);
                    case UNPAID_LEAVE -> "nghi khong luong".contains(term);
                };
    }

    private String searchText(String value) {
        return Normalizer.normalize(value.toLowerCase(Locale.ROOT),Normalizer.Form.NFD)
                .replaceAll("\\p{M}+","").replace('đ','d').replace('_',' ');
    }

    private VisiblePage visiblePage(long employee, Filter filter, Access actor, Predicate<Row> matches) {
        if (filter.from()!=null && filter.to()!=null && filter.from().isAfter(filter.to()))
            throw new BusinessRuleException("Ngày bắt đầu phải trước hoặc bằng ngày kết thúc.");
        int limit = filter.limit()==null ? 20 : filter.limit();
        var items = new ArrayList<Row>();
        var checked = new HashMap<LocalDate,Boolean>();
        Long before = filter.beforeId();
        // Apply resource-date scope before counting results or exposing a cursor.
        while (true) {
            var batch = rows(employee,filter,before,null,limit+1);
            for (var row : batch) {
                before = row.summary().id();
                if (!matches.test(row)) continue;
                if (!row.dates().stream().allMatch(d -> checked.computeIfAbsent(d,x -> allowed(actor,employee,x))))
                    continue;
                if (items.size()==limit) return new VisiblePage(items,items.getLast().summary().id());
                items.add(row);
            }
            if (batch.size()<=limit) return new VisiblePage(items,null);
        }
    }

    public History detail(long employee, long id, String username) {
        var actor = viewer(username,employee);
        var row = rows(employee,new Filter(null,null,null,null,null,null),null,id,1).stream()
                .filter(r -> r.dates().stream().allMatch(d -> allowed(actor,employee,d)))
                .findFirst().orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn nghỉ."));
        var shifts = jdbc.query("""
                select work_date,slot,scheduled_shift_id from leave_request_days where request_id=?
                order by work_date,case slot when 'MORNING_SHIFT' then 1 else 2 end
                """,(rs,n) -> new Shift(rs.getObject(1,LocalDate.class),Unit.valueOf(rs.getString(2)),rs.getLong(3)),id);
        var cancellations = jdbc.query("""
                select w.id,case when w.status='PENDING' then 'PENDING_CANCELLATION_APPROVAL' else w.status end,
                    w.version,w.request_code,w.reason,w.submitted_at
                from leave_cancellation_requests c join workflow_requests w on w.id=c.request_id
                where c.original_leave_request_id=? order by w.id
                """,(rs,n) -> {
            var submitted = rs.getTimestamp(6);
            return new Cancellation(rs.getLong(1),rs.getString(2),rs.getLong(3),rs.getString(4),rs.getString(5),
                    submitted == null ? null : submitted.toInstant());
        },id);
        // REQUEST_CANCEL is recorded against the original but returns the new workflow ID.
        var events = jdbc.query("""
                select workflow,operation,result->>'status',cast(result->>'version' as bigint),recorded_at from (
                    select request_id as workflow,operation,result,recorded_at from leave_request_commands where request_id=?
                    union all
                    select cast(result->>'workflowId' as bigint),operation,result,recorded_at from leave_workflow_commands
                    where workflow_id=? or workflow_id in (
                        select request_id from leave_cancellation_requests where original_leave_request_id=?)
                ) events order by recorded_at,workflow,4
                """,(rs,n) -> new Event(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getLong(4),
                        rs.getTimestamp(5).toInstant()),id,id,id);
        var manager=actor.withoutSelfGrants();
        boolean managementAudit=!Objects.equals(actor.employeeId(),employee) && allowed(manager,employee,actor.date())
                && row.dates().stream().allMatch(date -> allowed(manager,employee,date));
        var corrections = jdbc.query(LeaveCorrectionService.HISTORY+" where c.request_id=? order by c.revision",(rs,n) -> {
            var revision = LeaveCorrectionService.revision(rs,n);
            return managementAudit ? revision : new com.peoplebase.api.leave.dto.LeaveRequestDtos.Revision(revision.revision(),
                    revision.beforeShiftId(),revision.afterShiftId(),revision.before(),revision.after(),revision.recordedAt(),null);
        },id);
        var effective = jdbc.query("""
                select work_date,slot,scheduled_shift_id from leave_effective_slots where request_id=?
                order by work_date,case slot when 'MORNING_SHIFT' then 1 else 2 end
                """,(rs,n) -> new Shift(rs.getObject(1,LocalDate.class),Unit.valueOf(rs.getString(2)),rs.getLong(3)),id);
        boolean mine = Boolean.TRUE.equals(jdbc.queryForObject(
                "select requester_id=? from workflow_requests where id=?",Boolean.class,actor.accountId(),id));
        var decisions = jdbc.query("""
                select d.request_id,d.decision,d.reason,d.decided_at,t.step_code,d.actor_id from approval_decisions d
                left join approval_tasks t on t.id=d.task_id
                where d.request_id=? or d.request_id in (select request_id from leave_cancellation_requests
                    where original_leave_request_id=?) order by d.decided_at,d.id
                """,(r,n)->new Decision(r.getLong(1),r.getString(2),r.getString(3),r.getTimestamp(4).toInstant(),r.getString(5),
                managementAudit?r.getLong(6):null),id,id);
        BigDecimal pendingDays = null, pendingSeconds = null;
        if (actor.employeeId() != null && actor.employeeId() == employee && row.personalStatus().startsWith("PENDING")) {
            if (row.summary().leaveType() == Type.ANNUAL_LEAVE) {
                pendingDays = jdbc.queryForObject("""
                        select -sum(days) from leave_balance_transactions
                        where employee_id=? and related_leave_request_id=? and transaction_kind='RESERVE'
                        """,BigDecimal.class,employee,id);
            } else if (row.summary().leaveType() == Type.COMPENSATORY_LEAVE) {
                pendingSeconds = compensatory.reservation(employee,id).orElse(null);
            }
        }
        var withdrawal = "CANCELLED".equals(row.personalStatus()) && events.stream().anyMatch(event -> "WITHDRAW".equals(event.operation()))
                ? jdbc.queryForObject("select cancellation_reason,cancelled_at from workflow_requests where id=?",
                    (rs,n) -> new Withdrawal(rs.getString(1),rs.getTimestamp(2).toInstant()),id) : null;
        var time = guard.businessTime();
        var requestBalances = row.summary().leaveType()==Type.ANNUAL_LEAVE && !Objects.equals(actor.employeeId(),employee)
                ? balances.requestBalances(actor,employee,id,(effective.isEmpty()?shifts:effective).stream().map(Shift::date).distinct().toList())
                : List.<RequestBalance>of();
        var steps = steps(actor,id);
        var reviews = managementAudit ? steps.stream().flatMap(s -> workflow.review(actor,employee,id,s,time,true).stream()).toList() : List.<Review>of();
        var routing = managementAudit ? jdbc.query("""
                select t.step_code,e.from_account_id,e.to_account_id,e.actor_id,e.reason,e.occurred_at
                from approval_routing_events e join approval_tasks t on t.id=e.task_id
                where e.request_id=? order by e.occurred_at,e.id
                """,(r,n)->new RoutingEvent(r.getString(1),r.getObject(2,Long.class),r.getLong(3),r.getLong(4),r.getString(5),
                r.getTimestamp(6).toInstant()),id) : List.<RoutingEvent>of();
        return new History(row.summary(),row.reason(),shifts,cancellations,events,corrections,effective,
                mine,steps,decisions,row.createdAt(),time.timezone(),pendingDays,pendingSeconds,withdrawal,
                personalActions(actor,employee,row,cancellations,time),requestBalances,reviews,routing);
    }

    private PersonalActions personalActions(Access actor,long employee,Row row,List<Cancellation> cancellations,BusinessDateContext time) {
        if (!Objects.equals(actor.employeeId(),employee)) return null;
        boolean canWithdraw = ("DRAFT".equals(row.personalStatus()) || row.personalStatus().startsWith("PENDING"))
                && auth.canSelf(actor,"leave.create",employee);
        if (!"APPROVED".equals(row.personalStatus())
                || cancellations.stream().anyMatch(c -> "PENDING_CANCELLATION_APPROVAL".equals(c.status()))
                || !auth.canEmployee(actor,"leave.cancel_request","leave.request_protected",employee,time.date())
                || !row.dates().stream().allMatch(date -> auth.canEmployee(actor,"leave.cancel_request","leave.request_protected",employee,date)))
            return new PersonalActions(canWithdraw,false,null);
        var blocker = workflow.cancellationBlocker(row.summary().id(),time);
        return new PersonalActions(false,blocker==null,blocker);
    }

    private List<Step> steps(Access actor,long original) {
        return jdbc.query("""
                select w.id,t.step_code,t.assigned_to_id,w.requester_id,w.reason,
                    exists(select from workflow_issues i where i.request_id=w.id and i.blocking and i.state='OPEN'
                        and not (t.step_code='MANAGER' and i.code='LEAVE_HR_UNAVAILABLE'))
                from workflow_requests w join approval_tasks t on w.current_step_no=t.step_no and t.request_id=w.id
                where w.status='PENDING' and t.status='PENDING' and (w.id=? or w.id in
                    (select request_id from leave_cancellation_requests where original_leave_request_id=?))
                """,(r,n)->new Step(r.getLong(1),r.getString(2),r.getObject(3,Long.class),
                r.getLong(4)==actor.accountId(),r.getBoolean(6),r.getString(5)),original,original);
    }

    public QueuePage queue(boolean cancellations, Long beforeId, String username) {
        return queue(cancellations,null,null,beforeId,username);
    }

    public QueuePage queue(boolean cancellations, QueueStage stage, QueueMode mode, Long beforeId, String username) {
        return queue(cancellations,stage,mode,beforeId,"",username);
    }

    public QueuePage queue(boolean cancellations, QueueStage stage, QueueMode mode, Long beforeId, String search, String username) {
        var actor = managementViewer(username);
        if (java.util.stream.Stream.of("leave.approve_hr","leave.approve_manager",
                "leave.reject","leave.cancel_approve","leave.reroute").noneMatch(actor::has))
            throw AuthorizationService.denied();
        if (beforeId!=null && beforeId<1) throw new BusinessRuleException("Mốc phân trang không hợp lệ.");
        if (mode==QueueMode.ROUTING && !actor.has("leave.reroute")) throw AuthorizationService.denied();
        return queue(actor,cancellations,stage,mode,beforeId,search,false);
    }

    public List<WorkTask> pendingApprovals(Access actor) {
        return queue(actor,false,null,QueueMode.MINE,null,"",true).items().stream().map(row -> {
            var request = row.request();
            return new WorkTask(WorkTask.Kind.LEAVE,request.id(),request.requestCode(),
                    new WorkTask.Person(row.employeeId(),row.employee().name(),row.employee().code()),
                    row.step().code(),row.submittedAt(),request.firstDate(),request.lastDate(),
                    request.leaveType().name(),request.requestedDays());
        }).toList();
    }

    private QueuePage queue(Access actor, boolean cancellations, QueueStage stage, QueueMode mode,
                            Long beforeId, String search, boolean actionableOnly) {
        var time=guard.businessTime();
        var term=searchText(search.strip());
        record Candidate(long id,long employee,long original,Instant submittedAt) {}
        long cursor=beforeId==null?Long.MAX_VALUE:beforeId;
        var result=new ArrayList<QueueRow>();
        var filter=new Filter(null,null,null,null,null,null);
        while (true) {
            var batch=jdbc.query("""
                    select w.id,l.employee_id,l.request_id,w.submitted_at from workflow_requests w
                    left join leave_cancellation_requests c on c.request_id=w.id
                    join leave_requests l on l.request_id=coalesce(c.original_leave_request_id,w.id)
                    where w.status='PENDING' and w.id<? and (c.request_id is not null)=?
                    order by w.id desc limit 50
                    """,(r,n)->new Candidate(r.getLong(1),r.getLong(2),r.getLong(3),
                    r.getTimestamp(4)==null ? null : r.getTimestamp(4).toInstant()),cursor,cancellations);
            for (var candidate:batch) {
                cursor=candidate.id();
                long employee=candidate.employee();
                if (Objects.equals(actor.employeeId(),employee)||!allowed(actor,employee,actor.date())) continue;
                var row=rows(employee,filter,null,candidate.original(),1).stream().findFirst().orElse(null);
                if (row==null||!row.dates().stream().allMatch(d->allowed(actor,employee,d))) continue;
                var step=steps(actor,candidate.original()).stream().filter(s->s.workflowId()==candidate.id()).findFirst().orElse(null);
                if (step==null||step.mine()) continue;
                if (stage==QueueStage.HR && !"HR".equals(step.code()) || stage==QueueStage.MANAGER
                        && !List.of("MANAGER","CEO_MANAGER_HR").contains(step.code())) continue;
                if (mode==QueueMode.MINE && !Objects.equals(step.assigned(),actor.accountId())
                        || mode==QueueMode.BLOCKED && !(step.blocked() || !cancellations && step.assigned()==null)) continue;
                String needed=switch (step.code()) {
                    case "HR" -> "leave.approve_hr";
                    case "CANCELLATION" -> "leave.cancel_approve";
                    default -> "leave.approve_manager";
                };
                var resourceDates = new HashSet<>(row.dates());
                resourceDates.add(actor.date());
                boolean decision=resourceDates.stream().allMatch(d->
                        auth.canEmployee(actor,needed,"leave.approve_protected",employee,d)
                        && (!"CEO_MANAGER_HR".equals(step.code()) || auth.canEmployee(actor,"leave.approve_hr","leave.approve_protected",employee,d)));
                boolean routing=!cancellations && resourceDates.stream().allMatch(d->
                        auth.canEmployee(actor,"leave.reroute","leave.approve_protected",employee,d));
                if (actionableOnly) {
                    if (!workflow.review(actor,employee,candidate.original(),step,time,false)
                            .map(review -> review.approve() || review.reject()).orElse(false)) continue;
                } else if (!decision && !routing) continue;
                if (mode==QueueMode.ROUTING && (!routing || !workflow.review(actor,employee,candidate.original(),step,time,false)
                        .map(Review::reroute).orElse(false))) continue;
                var person=label(actor,employee);
                var cancellation=cancellations?jdbc.queryForObject("""
                        select id,version,request_code,reason,submitted_at from workflow_requests where id=?
                        """,(rs,n)->new Cancellation(rs.getLong(1),"PENDING_CANCELLATION_APPROVAL",rs.getLong(2),
                        rs.getString(3),rs.getString(4),rs.getTimestamp(5).toInstant()),candidate.id()):null;
                if (!term.isEmpty() && !matches(row,null,term) && !searchText(Objects.toString(person.code(),"")).contains(term)
                        && !searchText(Objects.toString(person.name(),"")).contains(term)
                        && (cancellation==null || !searchText(cancellation.requestCode()).contains(term))) continue;
                if (!actionableOnly && result.size()==20) return new QueuePage(result,result.getLast().step().workflowId());
                result.add(new QueueRow(employee,row.summary(),step,person,row.units(),cancellation,candidate.submittedAt()));
            }
            if(batch.size()<50) return new QueuePage(result,null);
        }
    }

    private List<Row> rows(Long employee, Filter f, Long before, Long id, int limit) {
        return jdbc.query("""
                select w.id,l.employee_id,w.request_code,l.leave_type_code,w.version,w.reason,w.created_at,w.status,t.step_code,
                    case when w.status<>'PENDING' then w.status when t.step_code='HR' then 'PENDING_HR_APPROVAL'
                        else 'PENDING_MANAGER_APPROVAL' end as state,
                    array_agg(d.work_date order by d.work_date) as dates,
                    array_agg(distinct d.slot order by d.slot) as units,
                    (select case when v.status='PENDING' then 'PENDING_CANCELLATION_APPROVAL' else v.status end
                        from leave_cancellation_requests c join workflow_requests v on v.id=c.request_id
                        where c.original_leave_request_id=w.id order by v.id desc limit 1) as cancellation_status,
                    array(select a.work_date from leave_shift_corrections c join scheduled_shifts a
                        on a.id in (c.before_shift_id,c.after_shift_id) where c.request_id=w.id) as corrected
                from leave_requests l join workflow_requests w on w.id=l.request_id
                join leave_current_days d on d.request_id=l.request_id
                left join approval_tasks t on t.request_id=w.id and t.step_no=w.current_step_no
                where l.employee_id=coalesce(cast(? as bigint),l.employee_id) and w.id<coalesce(cast(? as bigint),9223372036854775807)
                    and w.id=coalesce(cast(? as bigint),w.id)
                    and l.leave_type_code=coalesce(?,l.leave_type_code) and w.status=coalesce(?,w.status)
                group by w.id,l.employee_id,l.leave_type_code,t.step_code
                having bool_or(d.work_date between coalesce(cast(? as date),d.work_date)
                    and coalesce(cast(? as date),d.work_date))
                order by w.id desc limit ?
                """,(rs,n) -> {
            var dates = Arrays.stream((java.sql.Date[])rs.getArray("dates").getArray())
                    .map(java.sql.Date::toLocalDate).toList();
            var summary = new Summary(rs.getLong("id"),rs.getString("request_code"),
                    Type.valueOf(rs.getString("leave_type_code")),rs.getString("state"),rs.getLong("version"),
                    dates.getFirst(),dates.getLast(),BigDecimal.valueOf(dates.size()).divide(BigDecimal.TWO));
            var history = new ArrayList<>(dates);
            Arrays.stream((java.sql.Date[])rs.getArray("corrected").getArray())
                    .map(java.sql.Date::toLocalDate).forEach(history::add);
            var units = Arrays.stream((String[])rs.getArray("units").getArray()).map(Unit::valueOf).toList();
            var status = rs.getString("status");
            if ("PENDING".equals(status) && List.of("HR","MANAGER").contains(Objects.toString(rs.getString("step_code"),"")))
                status = summary.status();
            return new Row(rs.getLong("employee_id"),summary,rs.getString("reason"),history,rs.getTimestamp("created_at").toInstant(),
                    units,status,rs.getString("cancellation_status"));
        },employee,before,id,Objects.toString(f.leaveType(),null),Objects.toString(f.status(),null),f.from(),f.to(),limit);
    }
}
