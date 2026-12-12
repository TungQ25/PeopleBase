package com.peoplebase.api.leave.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.leave.dto.LeaveRequestDtos.*;
import com.peoplebase.api.leave.repository.LeaveBalanceJournal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
public class LeaveCorrectionService {
    private static final String CORRECT = "leave.correct_request";
    private final LeavePolicyGuard guard;
    private final LeaveWorkflowService workflow;
    private final LeaveRequestSources sources;
    private final LeaveBalanceJournal evidence;
    private final JdbcTemplate jdbc;

    static final String HISTORY = """
            select c.*,b.work_date as old_date,b.slot as old_unit,a.work_date as new_date,a.slot as new_unit
            from leave_shift_corrections c join scheduled_shifts b on b.id=c.before_shift_id
            join scheduled_shifts a on a.id=c.after_shift_id
            """;

    static Revision revision(ResultSet r,int n) throws SQLException {
        return new Revision(r.getLong("revision"),r.getLong("before_shift_id"),r.getLong("after_shift_id"),
                new Detail(r.getObject("old_date",LocalDate.class),Unit.valueOf(r.getString("old_unit"))),
                new Detail(r.getObject("new_date",LocalDate.class),Unit.valueOf(r.getString("new_unit"))),
                r.getTimestamp("recorded_at").toInstant());
    }

    @Transactional
    public Revision correct(Long employee, Long request, @Valid @NotNull Correction input, String username) {
        var actor = guard.access(username,CORRECT);
        if (employee.equals(actor.employeeId())) throw AuthorizationService.denied();
        var date = input.replacement().date();
        var type = jdbc.query("select leave_type_code from leave_requests where request_id=? and employee_id=?",
                (r,n) -> r.getString(1),request,employee).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn nghỉ."));
        var ctx = guard.begin(username,type,employee,date,CORRECT,"leave.approve_protected",true);
        long actorId = ctx.actor().accountId();
        var old = jdbc.query(HISTORY+" where c.request_key=?",(r,n) -> {
            var v = revision(r,n);
            if (r.getLong("request_id")!=request || r.getLong("actor_id")!=actorId
                    || r.getLong("evidence_asset_id")!=input.evidenceAssetId() || !r.getString("reason").equals(input.reason().trim())
                    || v.revision()-1!=input.expectedRevision() || v.beforeShiftId()!=input.sourceShiftId()
                    || !v.after().equals(input.replacement())) throw new ConflictException("Mã lệnh đã được sử dụng.");
            guard.checkTarget(ctx,ctx.actor(),v.before().date());
            return v;
        },input.requestKey());
        if (!old.isEmpty()) return old.getFirst();
        if (input.replacement().unit()==Unit.DAY || date.isAfter(ctx.time().date()))
            throw new BusinessRuleException("Chỉ hiệu chỉnh từng ca lịch sử.");
        if (!evidence.evidence(input.evidenceAssetId(),actorId)) throw new BusinessRuleException("Thiếu chứng từ hợp lệ.");
        var current = jdbc.query("""
                select d.original_shift_id,d.work_date,d.slot from leave_current_days d
                join workflow_requests w on w.id=d.request_id and w.status='APPROVED'
                join leave_workflow_slots s on s.request_id=d.request_id
                    and s.scheduled_shift_id=d.scheduled_shift_id
                where d.request_id=? and d.scheduled_shift_id=? and lower(s.leave_span)<=?
                    and (select coalesce(max(revision),0) from leave_shift_corrections where request_id=d.request_id)=?
                    and not exists(select from leave_cancellation_requests c join workflow_requests x on x.id=c.request_id
                        where c.original_leave_request_id=d.request_id and x.status='PENDING')
                for update of w
                """,(r,n) -> new LeaveRequestSources.Slot(new Detail(r.getObject(2,LocalDate.class),
                        Unit.valueOf(r.getString(3))),r.getLong(1)),request,input.sourceShiftId(),
                Timestamp.from(ctx.time().checkedAt()),input.expectedRevision()).stream().findFirst()
                .orElseThrow(() -> new ConflictException("Ca chưa bắt đầu, đang chờ hủy hoặc phiên bản đã thay đổi."));
        guard.checkTarget(ctx,ctx.actor(),current.detail().date());
        workflow.requireUnconsumed(request);
        var next = sources.historical(employee,ctx.actor(),ctx.time(),input.replacement(),request);
        if (next.shiftId()==input.sourceShiftId() || !Boolean.TRUE.equals(jdbc.queryForObject("""
                select (s.work_date+r.start_time) at time zone s.business_timezone<=?
                    and not exists(select from leave_current_days where request_id=? and scheduled_shift_id=s.id)
                    and not exists(select from attendance_results where scheduled_shift_id=s.id)
                    and not exists(select from payroll_work_credit_results where scheduled_shift_id=s.id)
                    and (?<>'ANNUAL_LEAVE' or exists(select from leave_entitlements e where e.employee_id=s.employee_id
                        and e.leave_year @> s.work_date and e.leave_year @> cast(? as date)))
                    and (?<>'COMPENSATORY_LEAVE' or r.end_time-r.start_time=prior.end_time-prior.start_time)
                from scheduled_shifts s join shift_revisions r on r.id=s.shift_revision_id
                join scheduled_shifts b on b.id=? join shift_revisions prior on prior.id=b.shift_revision_id
                where s.id=?
                """,Boolean.class,Timestamp.from(ctx.time().checkedAt()),request,type,current.detail().date(),type,
                input.sourceShiftId(),next.shiftId())))
            throw new ConflictException("Ca không hợp lệ, đã có kết quả hoặc thay đổi quỹ cần đối soát.");
        long number = input.expectedRevision()+1;
        jdbc.update("""
                insert into leave_shift_corrections(request_id,revision,request_key,original_shift_id,before_shift_id,
                    after_shift_id,actor_id,reason,evidence_asset_id,recorded_at) values (?,?,?,?,?,?,?,?,?,?)
                """,request,number,input.requestKey(),current.shiftId(),input.sourceShiftId(),next.shiftId(),actorId,
                input.reason().trim(),input.evidenceAssetId(),Timestamp.from(ctx.time().checkedAt()));
        workflow.reconcileAttendance(request, actorId, input.reason());
        guard.audit(ctx,"LEAVE_SHIFT_CORRECTION","LeaveRequest",request,input.reason(),
                Map.of("shiftId",input.sourceShiftId().toString(),"revision",input.expectedRevision().toString()),
                Map.of("shiftId",Long.toString(next.shiftId()),"revision",Long.toString(number),
                        "evidenceAssetId",input.evidenceAssetId().toString(),"requestKey",input.requestKey().toString()));
        return jdbc.queryForObject(HISTORY+" where c.request_key=?",LeaveCorrectionService::revision,input.requestKey());
    }
}
