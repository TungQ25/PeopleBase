package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.MissingAttendanceDtos.*;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.*;
import com.peoplebase.api.attendance.entity.MissingAttendanceRequest.IntakeSource;
import com.peoplebase.api.attendance.repository.MissingAttendanceRequestRepository;
import com.peoplebase.api.attendance.service.AttendanceCalculationEngine.Input;
import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.enums.AccountType;
import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.WorkflowGrantResolver;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.common.snapshot.Snapshots.*;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.sql.Timestamp;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;
import tools.jackson.databind.ObjectMapper;

@Service
@Validated
@RequiredArgsConstructor
public class MissingAttendanceService {
    public static final String CREATE = "attendance.create_missing_request";
    public static final String APPROVE = "attendance.approve_missing_request";
    private final AuthorizationService auth;
    private final WorkflowGrantResolver grants;
    private final UserAccountRepository accounts;
    private final ScheduleAssignmentEmployeeLock employeeLock;
    private final ScheduleSourceCorrectionService corrections;
    private final AttendanceCycleScheduleLock scheduleLock;
    private final WorkCalendarDateLock dateLock;
    private final ScheduledShiftPreviewService preview;
    private final ManualAttendanceService manual;
    private final AttendanceCalculationEngine engine;
    private final EmployeeIdentityService calendar;
    private final MissingAttendanceRequestRepository requests;
    private final JdbcTemplate jdbc;
    private final EntityManager em;
    private final Clock clock;
    private final ObjectMapper json;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Receipt submitSelf(@Valid @NotNull SelfRequest input, String username) {
        return submit(null, input, null, username);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Receipt submitOnBehalf(@NotNull @Positive Long employee, @Valid @NotNull OnBehalfRequest hr,
                                  String username) {
        return submit(employee, hr.request(), hr, username);
    }

    private void authorize(AuthorizationService.Access actor, Long employee, boolean onBehalf) {
        if (employee == null) throw AuthorizationService.denied();
        if (onBehalf && employee.equals(actor.employeeId())) throw AuthorizationService.denied();
        if (!onBehalf && !auth.canSelf(actor, CREATE, employee)) throw AuthorizationService.denied();
        // No protected grant for this action. Never borrow the manual-entry or read grant.
        if (!auth.canEmployee(actor, CREATE, null, employee, actor.date()))
            throw AuthorizationService.denied();
    }

    private WorkflowGrantResolver.Proof grantForDates(AuthorizationService.Access actor, Long employee, LocalDate date) {
        var today = auth.employeeAccess(actor, employee, actor.date());
        var workDay = auth.employeeAccess(actor, employee, date);
        if (today.protectedTarget() || workDay.protectedTarget()) throw AuthorizationService.denied();
        return grants.proof(actor, CREATE, List.of(today, workDay));
    }

    void checkOnBehalf(AuthorizationService.Access actor, Long employee, LocalDate date) {
        authorize(actor,employee,true);
        grantForDates(actor,employee,date);
    }

    boolean canSubmitOnBehalf(AuthorizationService.Access actor,Long employee,LocalDate date) {
        try {
            checkOnBehalf(actor,employee,date);
            return true;
        } catch (org.springframework.security.access.AccessDeniedException denied) {
            return false;
        }
    }

    private Receipt submit(Long target, SelfRequest input, OnBehalfRequest hr, String username) {
        accounts.lockByType(AccountType.SYSTEM_OWNER).orElseThrow(AuthorizationService::denied);
        var actor = auth.access(username);
        Long employee = hr == null ? actor.employeeId() : target;
        IntakeSource source = hr == null ? IntakeSource.SELF_SERVICE : IntakeSource.HR_ON_BEHALF;
        Long evidence = hr == null ? null : hr.evidenceAssetId();
        authorize(actor, employee, hr != null);
        var account = accounts.lockById(actor.accountId()).orElseThrow(AuthorizationService::denied);
        employeeLock.lock(employee);
        corrections.lockEmployeeSources(List.of(employee));
        var fresh = auth.access(username);
        if (!fresh.accountId().equals(actor.accountId())) throw AuthorizationService.denied();
        authorize(fresh, employee, hr != null);

        String code = "MA-" + input.requestKey();
        String reason = input.reason().strip();
        Instant proposed = input.proposedEventAt();
        if (hr != null && (hr.receivedAt().getNano() % 1000 != 0 || hr.receivedAt().isBefore(proposed)))
            throw new BusinessRuleException("Thời điểm tiếp nhận phải từ lúc chấm công và chính xác đến microsecond.");
        if (proposed.getNano() % 1000 != 0)
            throw new BusinessRuleException("Thời điểm chấm công chỉ hỗ trợ đến microsecond.");
        var shift = jdbc.queryForList("""
                select work_date, schedule_id from scheduled_shifts where id=? and employee_id=?
                """, input.scheduledShiftId(), employee).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy ca làm việc."));
        LocalDate date = ((java.sql.Date) shift.get("work_date")).toLocalDate();
        var proof = grantForDates(fresh, employee, date);
        var existing = jdbc.queryForList("select id from workflow_requests where request_code=?", Long.class, code);
        if (!existing.isEmpty()) {
            var stored = requests.findWithWorkflow(existing.getFirst()).orElseThrow(this::keyConflict);
            var w = stored.getWorkflowRequest();
            if (!stored.getTargetEmployeeId().equals(employee) || !w.getRequester().getId().equals(actor.accountId())
                    || !stored.getScheduledShiftId().equals(input.scheduledShiftId())
                    || stored.getEventType() != input.eventType() || !stored.getProposedEventAt().equals(proposed)
                    || !reason.equals(w.getReason()) || stored.getIntakeSource() != source
                    || !Objects.equals(evidence, w.getEvidenceAssetId())
                    || !Objects.equals(input.sourceCorrectionId(),sourceCorrection(w.getId()))
                    || (hr != null && !hr.receivedAt().equals(stored.getReceivedAt())))
                throw keyConflict();
            return new Receipt(w.getId(), w.getStatus().name(), w.getVersion(), stored.getReceivedAt(), true);
        }

        scheduleLock.lockAll(List.of(((Number) shift.get("schedule_id")).longValue()));
        dateLock.lock(date);
        calendar.lockBusinessDate(clock);
        var settings = calendar.lockSettingsAt(date, clock);
        var day = preview.project(employee, new PreviewRequest(date, date.plusDays(1)), username,
                CREATE, null, false, false).days().getFirst();
        manual.requireEmployment(employee, day, evidence);
        if (hr != null) {
            manual.requireEvidence(evidence, fresh);
            if (!jdbc.queryForObject("""
                    select exists(select from document_assets where id=? and classification='ATTENDANCE_EVIDENCE')
                    """, Boolean.class, evidence))
                throw new ResourceNotFoundException("Chứng từ chấm công không khả dụng.");
        }
        var cutoff = jdbc.queryForList("""
                select missing_cutoff_days from attendance_policy_versions
                where effective_period @> cast(? as date) and approved_at<=? for share
                """, Integer.class, date, Timestamp.from(clock.instant()));
        if (cutoff.size() != 1) throw new ConflictException("Chưa xác định được chính sách chấm công.");
        if (proposed.isAfter(clock.instant())) throw new BusinessRuleException("Thời điểm chấm công chưa xảy ra.");
        requireMissing(employee, day, input.scheduledShiftId(), input.eventType().name(), proposed, null,input.sourceCorrectionId());
        long permission = jdbc.queryForList("select id from permissions where code=? and active for share",
                Long.class, APPROVE).stream().findFirst()
                .orElseThrow(() -> new ConflictException("Thiếu quyền duyệt bổ sung chấm công."));
        var business = calendar.lockBusinessDate(clock);
        Instant now = business.checkedAt().truncatedTo(ChronoUnit.MICROS);
        Instant received = hr == null ? now : hr.receivedAt();
        MissingAttendanceRules.validateReceipt(date, cutoff.getFirst(), ZoneId.of(settings.timezone()), received, now);
        var current = auth.access(username);
        if (!current.accountId().equals(account.getId()) || !proof.equals(grantForDates(current, employee, date)))
            throw AuthorizationService.denied();
        authorize(current, employee, hr != null);
        return enqueue(input, account, employee, permission, now, business.date(),
                new Intake(source, received, evidence));
    }

    private record Intake(IntakeSource source, Instant received, Long evidence) {}

    private Receipt enqueue(SelfRequest input, UserAccount account, Long employee, long permission,
                            Instant now, LocalDate routingDate, Intake intake) {
        String reason = input.reason().strip();
        Instant proposed = input.proposedEventAt();
        long id = jdbc.queryForObject("""
                insert into workflow_requests(request_code,request_type,requester_id,target_employee_id,reason,
                    updated_by_id,evidence_asset_id)
                values (?,'MISSING_ATTENDANCE',?,?,?,?,?) returning id
                """, Long.class, "MA-" + input.requestKey(), account.getId(), employee, reason,
                account.getId(), intake.evidence());
        if (requests.insertDraftPayload(id, input.scheduledShiftId(), input.eventType().name(),
                proposed, intake.source().name(), intake.received(),input.sourceCorrectionId()) != 1) throw new ConflictException("Không thể lưu yêu cầu.");
        if(input.sourceCorrectionId()!=null)jdbc.update("insert into missing_attendance_schedule_sources(request_id,source_correction_id,slot) select ?,?,slot from scheduled_shifts where id=?",id,input.sourceCorrectionId(),input.scheduledShiftId());
        var route = new RoutingSnapshot(1, List.of(new ApprovalStep(1, "MISSING_ATTENDANCE", permission,
                null, "PERMISSION_QUEUE")), false, null, null, null, null, "MISSING_ATTENDANCE");
        jdbc.update("""
                insert into approval_tasks(request_id,step_no,step_code,required_permission_id,routing_business_date,status)
                values (?,1,'MISSING_ATTENDANCE',?,?,'PENDING')
                """, id, permission, routingDate);
        long version = jdbc.queryForObject("""
                update workflow_requests set status='PENDING',submitted_at=?,routing_snapshot=cast(? as jsonb),
                    current_step_no=1,version=version+1 where id=? returning version
                """, Long.class, Timestamp.from(now), json.writeValueAsString(route), id);
        // The shift remains the source even if its period has not been created yet.
        jdbc.update("""
                insert into attendance_issues(period_id,employee_id,scheduled_shift_id,missing_request_id,
                    code,blocking,details,created_by_id)
                select p.id,s.employee_id,s.id,?,'PENDING_MISSING_ATTENDANCE',true,?,?
                from scheduled_shifts s
                left join attendance_cycle_schedules cs on cs.schedule_id=s.schedule_id
                    and cs.effective_period @> s.work_date
                left join attendance_periods p on p.cycle_id=cs.cycle_id and p.period_span @> s.work_date
                where s.id=?
                """, id, "Missing attendance request #" + id, account.getId(), input.scheduledShiftId());
        var audit = new AuditLog();
        audit.setActor(account);
        audit.setActorUsername(account.getUsername());
        audit.setAction("MISSING_ATTENDANCE_SUBMITTED");
        audit.setEntityType("MissingAttendanceRequest");
        audit.setEntityId(id);
        audit.setReason(reason);
        audit.setOccurredAt(LocalDateTime.ofInstant(now, ZoneOffset.UTC));
        var facts = new LinkedHashMap<>(Map.of("scheduledShiftId", input.scheduledShiftId().toString(),
                "employeeId", employee.toString(), "eventType", input.eventType().name(),
                "proposedEventAt", proposed.toString(), "source", intake.source().name(), "status", "PENDING",
                "receivedAt", intake.received().toString(), "submittedAt", now.toString()));
        if (intake.evidence() != null) facts.put("evidenceAssetId", intake.evidence().toString());
        audit.setAfterData(new AuditData(1, facts));
        em.persist(audit);
        return new Receipt(id, "PENDING", version, intake.received(), false);
    }

    void requireMissing(Long employee, DayPreview day, Long shiftId, String event, Instant proposedAt, Long requestId) {
        requireMissing(employee,day,shiftId,event,proposedAt,requestId,requestId==null?null:sourceCorrection(requestId));
    }
    Long sourceCorrection(long request) {
        return jdbc.queryForList("select source_correction_id from missing_attendance_schedule_sources where request_id=?",Long.class,request).stream().findFirst().orElse(null);
    }
    private void requireMissing(Long employee, DayPreview day, Long shiftId, String event, Instant proposedAt, Long requestId,Long expectedCorrection) {
        if(!Objects.equals(day.sourceCorrectionId(),expectedCorrection))throw new ConflictException("Nguồn lịch đã đổi; yêu cầu phải pin đúng correction hiện hành.");
        var shift = day.storedShifts().stream().filter(s -> s.id().equals(shiftId)
                && (day.sourceCorrectionId()!=null || Boolean.TRUE.equals(s.matchesPreviewSources()))).findFirst()
                .orElseThrow(() -> new ConflictException("Ca làm việc không còn khớp lịch."));
        if (day.calendar() != null
                || day.contexts().contains("TEMPORARILY_INACTIVE"))
            throw new ConflictException("Ca làm việc không đủ điều kiện bổ sung chấm công.");
        var proposed = new Input(null, null, event, proposedAt, false, false);
        if (!shift.slot().name().equals(engine.match(List.of(proposed), day, null).getFirst().slot()))
            throw new BusinessRuleException("Thời điểm đề nghị nằm ngoài cửa sổ chấm công của ca.");
        var logs = jdbc.query("select * from attendance_day_inputs(?,cast(? as date),?) where event_type=?",
                (rs, n) -> new Input(rs.getLong("log_id"), rs.getObject("log_revision_id", Long.class),
                        event, rs.getTimestamp("event_at").toInstant(), rs.getBoolean("voided"),
                        rs.getBoolean("excluded")), employee, day.workDate(), day.settings().timezone(), event);
        if (engine.match(logs, day, null).stream().anyMatch(m -> shift.slot().name().equals(m.slot())))
            throw new ConflictException("Ca đã có lượt chấm công này.");
        if (jdbc.queryForObject("""
                select exists(select from missing_attendance_requests m join workflow_requests w on w.id=m.request_id
                where scheduled_shift_id=? and event_type=? and w.status in ('PENDING','APPROVED')
                and w.id is distinct from cast(? as bigint))
                """, Boolean.class, shift.id(), event, requestId))
            throw new ConflictException("Đã có yêu cầu bổ sung cho lượt chấm công này.");
    }

    private ConflictException keyConflict() {
        return new ConflictException("Mã gửi yêu cầu đã được sử dụng cho dữ liệu khác.");
    }

    /** Advisory SELF lookup. Reuse the writer's exact source, matching and duplicate checks without writing. */
    java.util.List<com.peoplebase.api.attendance.dto.MyAttendanceDtos.MissingEvent> availableEvents(
            Long employee, DayPreview day, Long shiftId, com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.Candidate candidate) {
        var events = new java.util.ArrayList<com.peoplebase.api.attendance.dto.MyAttendanceDtos.MissingEvent>();
        for (String event : java.util.List.of("CHECK_IN", "CHECK_OUT")) {
            var revision = candidate.revision();
            var proposed = AttendanceCalculationEngine.instant(day.workDate(),
                    "CHECK_IN".equals(event) ? revision.checkinFrom() : revision.checkoutFrom(), ZoneId.of(day.settings().timezone()));
            try {
                requireMissing(employee, day, shiftId, event, proposed, null, day.sourceCorrectionId());
                events.add(new com.peoplebase.api.attendance.dto.MyAttendanceDtos.MissingEvent(event, true, null));
            } catch (BusinessRuleException | ConflictException blocked) {
                events.add(new com.peoplebase.api.attendance.dto.MyAttendanceDtos.MissingEvent(event, false, blocked.getMessage()));
            }
        }
        return java.util.List.copyOf(events);
    }
}
