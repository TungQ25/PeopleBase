package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendanceCalculationDtos.CalculateRequest;
import com.peoplebase.api.attendance.dto.MissingAttendanceDtos.WorkflowCommand;
import com.peoplebase.api.attendance.dto.MissingAttendanceDtos.WorkflowResult;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.DayPreview;
import com.peoplebase.api.attendance.service.MissingAttendanceWorkflowService.Request;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import com.peoplebase.api.employee.service.EmployeeIdentityService.BusinessDateContext;
import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.*;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
class MissingAttendanceApplicationService {
    private final JdbcTemplate jdbc;
    private final EntityManager em;
    private final AttendanceCalculationService calculations;
    private final ScheduleSourceCorrectionService corrections;

    // The workflow already holds account, employee, request, schedule and work-date locks.
    @Transactional(propagation = Propagation.MANDATORY)
    WorkflowResult applyIfReady(Request r, DayPreview day, WorkflowResult approved,
                                UserAccount actor, BusinessDateContext time, WorkflowCommand command,
                                boolean explicit) {
        var periods = jdbc.queryForList("""
                select p.id from attendance_periods p
                join attendance_cycle_schedules cs on cs.cycle_id=p.cycle_id
                where cs.schedule_id=? and cs.effective_period @> cast(? as date)
                    and p.period_span @> cast(? as date) and p.state in ('OPEN','REVIEWING','REOPENED')
                for update of p for share of cs
                """, Long.class, r.schedule(), r.date(), r.date());
        if (periods.size() != 1)
            return defer(approved, explicit, "Chưa có kỳ công phù hợp hoặc kỳ đã chốt.");
        long period = periods.getFirst();
        var zone = ZoneId.of(day.settings().timezone());
        if (day.candidates().stream().anyMatch(c -> time.checkedAt().isBefore(
                AttendanceCalculationEngine.instant(r.date(), c.revision().endTime(), zone))))
            return defer(approved, explicit, "Chưa kết thúc các ca của ngày công.");
        // Serialize with payroll locking, then reread consumers in a fresh READ COMMITTED statement.
        jdbc.queryForList("""
                select id from payroll_periods where period_span @> cast(? as date) order by id for share
                """, Long.class, r.date());
        if (!corrections.canApplyMissing(r.employee(), r.date(), period))
            return defer(approved, explicit, "Nguồn công bị khóa hoặc cần đối soát trước khi áp dụng.");

        // Never swallow errors after the first write. A failed calculation rolls back the entire command.
        long log = jdbc.queryForObject("""
                insert into attendance_logs(employee_id,source,event_type,event_at,actor_id,missing_request_id,
                    evidence_asset_id,reason,recorded_at,idempotency_key)
                select target_employee_id,'MANUAL',?,?,?,id,evidence_asset_id,reason,?,?
                from workflow_requests where id=? and status='APPROVED' and version=? returning id
                """, Long.class, r.event(), Timestamp.from(r.proposed()), actor.getId(),
                Timestamp.from(time.checkedAt()), "missing:" + r.id(), r.id(), approved.version());
        var run = calculations.calculateForMissing(r.employee(),
                new CalculateRequest(r.date(), command.reason().strip()), actor.getUsername(), period);
        if (!"CALCULATED".equals(run.status()) || !run.current() || !java.util.Objects.equals(day.sourceCorrectionId(),run.sourceCorrectionId())
                || run.matches().stream().noneMatch(m -> Long.valueOf(log).equals(m.logId())
                        && "MATCHED".equals(m.status())))
            throw new ConflictException("Chưa tính lại được công từ lượt bổ sung.");

        long version = jdbc.queryForObject("""
                update workflow_requests set status='COMPLETED',version=version+1,updated_by_id=?,updated_at=?
                where id=? and status='APPROVED' and version=? returning version
                """, Long.class, actor.getId(), Timestamp.from(time.checkedAt()), r.id(), approved.version());
        var audit = new AuditLog();
        audit.setActor(actor);
        audit.setActorUsername(actor.getUsername());
        audit.setEntityType("MissingAttendanceRequest");
        audit.setEntityId(r.id());
        audit.setAction("MISSING_ATTENDANCE_APPLIED");
        audit.setOccurredAt(LocalDateTime.ofInstant(time.checkedAt(), ZoneOffset.UTC));
        audit.setReason(command.reason().strip());
        audit.setBeforeData(new AuditData(1, Map.of("status", "APPROVED", "version", Long.toString(approved.version()))));
        audit.setAfterData(new AuditData(1, Map.of("status", "COMPLETED", "version", Long.toString(version),
                "employeeId", Long.toString(r.employee()), "periodId", Long.toString(period),
                "decisionId", approved.decisionId().toString(), "logId", Long.toString(log),
                "runId", run.id().toString(), "sourceType",run.sourceType(),"requestKey", command.requestKey().toString())));
        em.persist(audit);
        return new WorkflowResult(r.id(), "COMPLETED", version, approved.decisionId());
    }

    private WorkflowResult defer(WorkflowResult approved, boolean explicit, String reason) {
        if (explicit) throw new ConflictException(reason);
        return approved;
    }
}
