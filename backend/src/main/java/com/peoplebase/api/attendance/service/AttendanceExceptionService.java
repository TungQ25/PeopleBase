package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendanceCalculationDtos.CalculateRequest;
import com.peoplebase.api.attendance.dto.AttendanceExceptionDtos.*;
import com.peoplebase.api.attendance.entity.AttendanceIssue.Code;
import com.peoplebase.api.attendance.service.AttendanceExceptionFoundation.Context;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.TreeMap;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AttendanceExceptionService {
    private final AttendanceExceptionFoundation foundation;
    private final AttendanceCalculationService calculations;
    private final AttendanceCycleScheduleLock schedules;
    private final WorkCalendarDateLock dates;
    private final ScheduleSourceCorrectionService corrections;
    private final JdbcTemplate jdbc;
    private final EntityManager em;

    @Transactional
    public ReviewReceipt review(long employee, long issue, ReviewRequest request, String username) {
        var action = request.resolution();
        boolean correction = action == ReviewAction.ATTENDANCE_CORRECTION;
        var ctx = foundation.lockCalculationIssue(employee, issue, username, correction);
        if (action == null || request.reason() == null || request.reason().isBlank()
                || request.reason().length() > 2000)
            throw new BusinessRuleException("Cần hướng xử lý và lý do hợp lệ.");
        boolean accept = action == ReviewAction.ACCEPT_AS_INCOMPLETE;
        if (accept ? ctx.code() != Code.INCOMPLETE
                : ctx.code() != Code.UNMATCHED && ctx.code() != Code.UNSCHEDULED_ATTENDANCE
                    && !(correction && ctx.code() == Code.LEAVE_ATTENDANCE_CONFLICT))
            throw new BusinessRuleException("Hướng xử lý không phù hợp với loại ngoại lệ.");

        var periods = lockPeriods(ctx, username, accept);
        long period = periods.get(ctx.workDate());
        String reason = request.reason().strip();
        var now = jdbc.queryForObject("select clock_timestamp()", Timestamp.class);
        audit(ctx, period, action, reason, now);
        int updated = jdbc.update("""
                update attendance_issues set state='RESOLVED', resolution=?, resolution_reason=?,
                    resolved_by_id=?, resolved_at=?
                where id=? and employee_id=? and state='OPEN' and blocking
                """, action.name(), reason, ctx.actorId(), now, issue, employee);
        if (updated != 1) throw new ConflictException("Ngoại lệ đã thay đổi.");
        if (correction) {
            periods.forEach((date, id) -> recalculate(ctx, date, id, reason, username));
        }
        return new ReviewReceipt(issue, period, ctx.code(), action, ctx.actorId(), now.toInstant());
    }

    private void recalculate(Context ctx, LocalDate date, long period, String reason, String username) {
        var run = calculations.calculateForCorrection(ctx.employeeId(),
                new CalculateRequest(date, reason), username, period);
        boolean originalDay = date.equals(ctx.workDate());
        if (!run.current() || run.id() == null
                || (originalDay && (run.id() == ctx.runId() || !run.sourceType().equals(ctx.sourceType().name())))
                || run.matches().stream().noneMatch(m -> ctx.logId().equals(m.logId()) && "EXCLUDED".equals(m.status())))
            throw new ConflictException("Chưa thể xác nhận kết quả tính lại sau điều chỉnh.");
    }

    private Map<LocalDate, Long> lockPeriods(Context ctx, String username, boolean accept) {
        var days = ctx.affectedDays();
        var ids = new TreeMap<LocalDate, Long>();
        for (var date : days) {
            Long schedule = date.equals(ctx.workDate())
                    ? jdbc.queryForObject("select schedule_id from reviewable_attendance_issues where issue_id=?",
                            Long.class, ctx.issueId())
                    : calculations.correctionSchedule(ctx.employeeId(), date, username);
            if (schedule == null) throw new ConflictException("Thiếu lịch của ngày công liên quan.");
            ids.put(date, schedule);
        }
        schedules.lockAll(ids.values());
        days.forEach(dates::lock);
        var periods = new TreeMap<LocalDate, Long>();
        for (var date : days) {
            if (!date.equals(ctx.workDate())
                    && !ids.get(date).equals(calculations.correctionSchedule(ctx.employeeId(), date, username)))
                throw new ConflictException("Lịch liên quan đã thay đổi.");
            periods.put(date, lockPeriod(ctx, date, ids.get(date), accept));
        }
        return periods;
    }

    private long lockPeriod(Context ctx, LocalDate date, long schedule, boolean accept) {
        var periods = jdbc.queryForList("""
                select p.id from attendance_cycle_schedules cs
                join attendance_periods p on p.cycle_id=cs.cycle_id and p.period_span @> cast(? as date)
                where cs.schedule_id=? and cs.effective_period @> cast(? as date)
                    and (p.state='REVIEWING' or (not ? and p.state in ('OPEN','REOPENED')))
                    and exists (select from reviewable_attendance_issues v join attendance_issues i on i.id=v.issue_id
                        where v.issue_id=? and (v.work_date<>cast(? as date)
                            or (v.schedule_id=cs.schedule_id and (i.period_id is null or i.period_id=p.id))))
                for update of p for share of cs
                """, Long.class, date, schedule, date, accept, ctx.issueId(), date);
        if (periods.size() != 1)
            throw new ConflictException(accept ? "Cần kỳ công REVIEWING cho ngày công này."
                    : "Không xác định được kỳ công cho phép xử lý.");
        long period = periods.getFirst();
        jdbc.queryForList("select id from payroll_periods where period_span @> cast(? as date) order by id for share",
                Long.class, date);
        if (corrections.locked(date, period))
            throw new ConflictException("Kỳ công hoặc dữ liệu lương đã khóa.");
        return period;
    }

    private void audit(Context ctx, long period, ReviewAction action, String reason, Timestamp now) {
        var facts = new HashMap<String, String>();
        facts.put("employeeId", Long.toString(ctx.employeeId()));
        facts.put("periodId", Long.toString(period));
        facts.put("workDate", ctx.workDate().toString());
        facts.put("sourceType", ctx.sourceType().name());
        facts.put("runId", Long.toString(ctx.runId()));
        facts.put("code", ctx.code().name());
        if (action == ReviewAction.ATTENDANCE_CORRECTION) facts.put("affectedDays", ctx.affectedDays().toString());
        if (ctx.resultId() != null) facts.put("resultId", ctx.resultId().toString());
        if (ctx.logId() != null) facts.put("logId", ctx.logId().toString());
        facts.put("grant", ctx.grant().toString());
        if (ctx.protectedGrant() != null) facts.put("protectedGrant", ctx.protectedGrant().toString());
        facts.put("state", "RESOLVED");
        facts.put("resolution", action.name());
        var actor = em.getReference(UserAccount.class, ctx.actorId());
        var audit = new AuditLog();
        audit.setActor(actor);
        audit.setActorUsername(actor.getUsername());
        audit.setAction(action.name());
        audit.setEntityType("AttendanceIssue");
        audit.setEntityId(ctx.issueId());
        audit.setReason(reason);
        audit.setBeforeData(new AuditData(1, Map.of("state", "OPEN")));
        audit.setAfterData(new AuditData(1, facts));
        audit.setOccurredAt(now.toInstant().atOffset(ZoneOffset.UTC).toLocalDateTime());
        em.persist(audit);
        em.flush();
    }
}
