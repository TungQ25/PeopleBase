package com.peoplebase.api.attendance.service;

import static com.peoplebase.api.attendance.service.AttendanceReadService.PROTECTED;
import static com.peoplebase.api.attendance.service.AttendanceReadService.VIEW;

import com.peoplebase.api.attendance.dto.AttendanceReadDtos.Page;
import com.peoplebase.api.attendance.dto.MissingAttendanceDtos.*;
import com.peoplebase.api.attendance.entity.MissingAttendanceRequest.IntakeSource;
import com.peoplebase.api.attendance.enums.AttendanceEventType;
import com.peoplebase.api.attendance.repository.SchedulePreviewSourceRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.auth.service.WorkflowGrantResolver;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.workflow.enums.WorkflowRequestStatus;
import com.peoplebase.api.worktasks.WorkTask;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, propagation = Propagation.REQUIRES_NEW)
public class MissingAttendanceQueryService {
    private final JdbcTemplate jdbc;
    private final AuthorizationService auth;
    private final WorkflowGrantResolver grants;
    private final EmployeeRepository employees;
    private final SchedulePreviewSourceRepository sources;
    private final MissingAttendanceWorkflowService workflow;
    private final ScheduleSourceCorrectionService corrections;
    private final EmployeeIdentityService calendar;
    private final Clock clock;

    private static final String FIELDS = """
            select m.request_id, m.target_employee_id, s.work_date, m.scheduled_shift_id, m.event_type,
                   m.proposed_event_at, m.intake_source, m.received_at, w.submitted_at, w.status, w.version,m.source_correction_id
            """;
    private static final String SOURCE = """
            from missing_attendance_requests m join workflow_requests w on w.id=m.request_id
            join scheduled_shifts s on s.id=m.scheduled_shift_id
            """;
    private static final String FILTER = """
            where m.target_employee_id=? and s.work_date>=? and s.work_date<?
              and (cast(? as varchar) is null or w.status=?)
            """;

    public Page<Summary> list(Long employee, LocalDate from, LocalDate to, WorkflowRequestStatus status,
                              int page, int size, String username) {
        if (page < 0 || size < 1 || size > 100 || from == null || to == null)
            throw new BusinessRuleException("Cần khoảng ngày, page không âm và size từ 1 đến 100.");
        ScheduleGenerationService.validateRange(from, to);
        var actor = viewer(employee, username);
        var dates = new TreeSet<>(sources.authorityDates(employee, from, to));
        dates.add(from);
        dates.add(to.minusDays(1));
        authorize(actor, employee, dates);
        String filter = status == null ? null : status.name();
        long total = jdbc.queryForObject("select count(*) " + SOURCE + FILTER, Long.class,
                employee, from, to, filter, filter);
        var items = jdbc.query(FIELDS + SOURCE + FILTER
                + " order by s.work_date desc, m.request_id desc limit ? offset ?",
                (rs,n) -> summary(rs), employee, from, to, filter, filter, size, (long) page * size);
        return new Page<>(page, size, total, items);
    }

    public Detail detail(Long employee, Long id, String username) {
        return read(employee, id, username).detail();
    }

    public History history(Long employee, Long id, String username) {
        return history(read(employee, id, username));
    }

    public ManagementReview managementReview(Long employee, Long id, String username) {
        var actor = auth.access(username).withoutSelfGrants();
        checkViewer(actor,employee);
        var row = read(employee,id,actor);
        var detail = row.detail();
        var request = detail.request();
        var day = request.workDate();
        var period = jdbc.query("""
                select p.id,p.state from missing_attendance_requests m
                join scheduled_shifts s on s.id=m.scheduled_shift_id
                left join missing_attendance_schedule_sources pin on pin.request_id=m.request_id
                left join schedule_source_corrections c on c.id=pin.source_correction_id
                join attendance_cycle_schedules cs on cs.schedule_id=coalesce(c.schedule_id,s.schedule_id)
                  and cs.effective_period @> s.work_date
                join attendance_periods p on p.cycle_id=cs.cycle_id and p.period_span @> s.work_date
                where m.request_id=?
                """,(rs,n) -> new Period(rs.getLong(1),rs.getString(2)),id).stream().findFirst().orElse(null);
        String blocker = null;
        if (detail.logId() == null) {
            if (period == null) blocker = "Chưa xác định được kỳ công để áp dụng.";
            else if ("FINALIZED".equals(period.state())) blocker = "Kỳ đã chốt. Cần mở lại kỳ đúng thẩm quyền trước khi áp dụng.";
            else if (!corrections.canApplyMissing(employee,day,period.id())) blocker = "Nguồn công bị khóa hoặc cần đối soát trước khi áp dụng.";
        }
        var actions = new ArrayList<Operation>();
        if (request.status() == WorkflowRequestStatus.PENDING && detail.pendingTaskId() != null) {
            if (workflow.canDecide(actor,employee,detail.requesterId(),day,detail.assignedToId())) {
                actions.add(Operation.REJECT);
                actions.add(Operation.APPROVE);
            }
            if (workflow.permits(actor,detail,Operation.WITHDRAW)) actions.add(Operation.WITHDRAW);
        }
        if (request.status() == WorkflowRequestStatus.APPROVED && detail.logId() == null && blocker == null
                && detail.decisionId() != null && workflow.permits(actor,detail,Operation.APPLY))
            actions.add(Operation.APPLY);
        var cutoff = jdbc.queryForList("""
                select missing_cutoff_days from attendance_policy_versions
                where effective_period @> cast(? as date) and approved_at<=?
                """,Integer.class,day,Timestamp.from(request.submittedAt() == null ? request.receivedAt() : request.submittedAt()));
        return new ManagementReview(detail,history(row),calendar.settingsAtDate(day,clock).timezone(),
                cutoff.size() == 1 ? day.plusDays(cutoff.getFirst()) : null,
                period == null ? null : period.id(),period == null ? null : period.state(),blocker,List.copyOf(actions));
    }

    private record Period(long id,String state) {}

    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public List<WorkTask> pendingApprovals(Access actor) {
        record Candidate(WorkTask task, long requester, Long assigned) {}
        var pending = jdbc.query("""
                select w.id,w.request_code,w.requester_id,w.submitted_at,t.assigned_to_id,
                       s.work_date,m.event_type,e.id employee_id,e.first_name || ' ' || e.last_name name,e.employee_code
                from missing_attendance_requests m join workflow_requests w on w.id=m.request_id
                join scheduled_shifts s on s.id=m.scheduled_shift_id
                join employees e on e.id=m.target_employee_id
                join approval_tasks t on t.request_id=w.id and t.step_no=w.current_step_no and t.status='PENDING'
                join permissions p on p.id=t.required_permission_id and p.code='attendance.approve_missing_request'
                where w.status='PENDING' and w.request_type='MISSING_ATTENDANCE'
                  and not exists (select from approval_decisions d where d.request_id=w.id)
                """, (rs,n) -> new Candidate(new WorkTask(WorkTask.Kind.ATTENDANCE,rs.getLong("id"),
                        rs.getString("request_code"),
                        new WorkTask.Person(rs.getLong("employee_id"),rs.getString("name"),rs.getString("employee_code")),
                        "ATTENDANCE_REVIEW",instant(rs,"submitted_at"),rs.getObject("work_date",LocalDate.class),null,
                        rs.getString("event_type"),null),rs.getLong("requester_id"),rs.getObject("assigned_to_id",Long.class)));
        return pending.stream().filter(row -> {
            var task = row.task();
            long employee = task.employee().id();
            return canViewManagement(actor,employee,task.firstDate())
                    && workflow.canDecide(actor,employee,row.requester(),task.firstDate(),row.assigned());
        }).map(Candidate::task).toList();
    }

    private History history(Row row) {
        var d = row.detail();
        var r = d.request();
        // A single-step workflow has bounded history. Keep causal order even when timestamps tie.
        var events = new ArrayList<Event>();
        if (r.intakeSource() == IntakeSource.HR_ON_BEHALF)
            events.add(new Event("RECEIVED", r.receivedAt(), null, null, null, null, null));
        if (r.submittedAt() != null)
            events.add(new Event("SUBMITTED", r.submittedAt(), d.requesterId(), d.reason(), null, null, null));
        if (d.decisionId() != null)
            events.add(new Event(row.decision(), row.decided(), row.reviewer(), row.decisionReason(),
                    d.decisionId(), null, null));
        if (row.cancelled() != null)
            events.add(new Event("WITHDRAWN", row.cancelled(), row.cancelledBy(), row.cancelReason(), null, null, null));
        if (d.logId() != null)
            events.add(new Event("APPLIED", row.recorded(), row.appliedBy(), row.applyReason(),
                    d.decisionId(), d.logId(), d.runId(),d.sourceType()));
        return new History(r.requestId(), r.version(), List.copyOf(events));
    }

    private record Row(Detail detail, String decision, Instant decided, Long reviewer, String decisionReason,
                       Instant cancelled, Long cancelledBy, String cancelReason,
                       Instant recorded, Long appliedBy, String applyReason) {}

    private Row read(Long employee, Long id, String username) {
        return read(employee,id,viewer(employee,username));
    }

    private Row read(Long employee, Long id, Access actor) {
        var row = jdbc.query(FIELDS + """
                ,w.requester_id,w.reason,w.evidence_asset_id,w.cancelled_at,w.cancellation_reason,
                w.updated_by_id,t.id task_id,t.assigned_to_id,d.id decision_id,d.task_outcome decision,d.decided_at,
                d.actor_id reviewer,d.reason decision_reason,l.id log_id,l.recorded_at,l.actor_id applied_by,
                a.reason apply_reason,cast(a.after_data->'values'->>'runId' as bigint) run_id,
                case when l.id is not null then coalesce(a.after_data->'values'->>'sourceType','BASE') end run_source_type
                """ + SOURCE + """
                left join approval_tasks t on t.request_id=w.id and t.step_no=w.current_step_no and t.status='PENDING'
                left join approval_decisions d on d.request_id=w.id
                left join attendance_logs l on l.missing_request_id=w.id
                left join audit_logs a on a.entity_type='MissingAttendanceRequest' and a.entity_id=w.id
                    and a.action='MISSING_ATTENDANCE_APPLIED' and a.after_data->'values'->>'logId'=cast(l.id as text)
                where m.target_employee_id=? and m.request_id=?
                """, (rs,n) -> new Row(new Detail(summary(rs), rs.getLong("requester_id"), rs.getString("reason"),
                        rs.getObject("evidence_asset_id", Long.class), rs.getObject("task_id", Long.class),
                        rs.getObject("assigned_to_id", Long.class), rs.getObject("decision_id", Long.class),
                        rs.getObject("log_id", Long.class), rs.getObject("run_id", Long.class),rs.getString("run_source_type")),
                        rs.getString("decision"), instant(rs,"decided_at"), rs.getObject("reviewer", Long.class),
                        rs.getString("decision_reason"), instant(rs,"cancelled_at"), rs.getObject("updated_by_id", Long.class),
                        rs.getString("cancellation_reason"), instant(rs,"recorded_at"), rs.getObject("applied_by", Long.class),
                        rs.getString("apply_reason")), employee, id).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy yêu cầu bổ sung chấm công."));
        authorize(actor, employee, Set.of(row.detail().request().workDate()));
        return row;
    }

    private Access viewer(Long employee, String username) {
        var actor = auth.access(username);
        checkViewer(actor,employee);
        return actor;
    }

    private void checkViewer(Access actor,Long employee) {
        if (!auth.canEmployee(actor, VIEW, PROTECTED, employee, actor.date())) throw AuthorizationService.denied();
        if (!employees.existsById(employee)) throw new ResourceNotFoundException("Không tìm thấy nhân viên.");
    }

    @Transactional(propagation = Propagation.MANDATORY,readOnly = true)
    boolean canViewManagement(Access actor,long employee,LocalDate day) {
        try {
            authorize(actor,employee,Set.of(day));
            return true;
        } catch (AccessDeniedException denied) {
            return false;
        }
    }

    private void authorize(Access actor, Long employee, Set<LocalDate> dates) {
        var checks = new ArrayList<AuthorizationService.EmployeeAccess>();
        checks.add(auth.employeeAccess(actor, employee, actor.date()));
        for (var date : dates) checks.add(auth.employeeAccess(actor, employee, date));
        grants.proof(actor, VIEW, checks);
        var protectedDates = checks.stream().filter(AuthorizationService.EmployeeAccess::protectedTarget).toList();
        if (!protectedDates.isEmpty()) grants.proof(actor, PROTECTED, protectedDates);
    }

    private Summary summary(ResultSet rs) throws SQLException {
        return new Summary(rs.getLong("request_id"), rs.getLong("target_employee_id"),
                rs.getObject("work_date", LocalDate.class), rs.getLong("scheduled_shift_id"),
                AttendanceEventType.valueOf(rs.getString("event_type")), instant(rs,"proposed_event_at"),
                IntakeSource.valueOf(rs.getString("intake_source")), instant(rs,"received_at"),
                instant(rs,"submitted_at"), WorkflowRequestStatus.valueOf(rs.getString("status")), rs.getLong("version"),rs.getObject("source_correction_id",Long.class));
    }

    private Instant instant(ResultSet rs, String name) throws SQLException {
        var value = rs.getTimestamp(name);
        return value == null ? null : value.toInstant();
    }
}
