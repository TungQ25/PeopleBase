package com.peoplebase.api.leave.service;

import com.peoplebase.api.leave.dto.BalanceEntry;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.employee.entity.Employee;
import com.peoplebase.api.leave.dto.CompensatoryLeaveDtos.*;
import com.peoplebase.api.leave.dto.LeaveWorkflowDtos.Command;
import com.peoplebase.api.leave.entity.LeaveType;
import com.peoplebase.api.leave.repository.CompensatoryJournal;
import com.peoplebase.api.leave.repository.CompensatoryJournal.Entry;
import com.peoplebase.api.leave.repository.LeaveBalanceJournal;
import com.peoplebase.api.organization.enums.ManagementLevel;
import com.peoplebase.api.organization.repository.EmployeeAssignmentRepository;
import jakarta.persistence.EntityManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
public class CompensatoryLeaveService {
    static final String CREDIT = "leave.credit_compensatory";
    static final String VIEW = "leave.view_compensatory";
    static final String ADJUST = "leave.adjust_compensatory";
    private final LeavePolicyGuard guard;
    private final AuthorizationService auth;
    private final CompensatoryJournal journal;
    private final LeaveBalanceJournal evidence;
    private final EmployeeAssignmentRepository assignments;
    private final EntityManager em;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private record Basis(long confirmation, BigDecimal delta, boolean reverse) {}

    @Transactional
    public AdjustmentReceipt adjust(Long employee, @NotNull @Valid Adjustment input, String username) {
        String permission = ADJUST;
        var actor = guard.access(username,permission);
        if (employee.equals(actor.employeeId()) || !auth.canEmployee(actor,permission,LeaveBalanceService.PROTECTED,
                employee,actor.date())) throw AuthorizationService.denied();
        var basis = jdbc.query("""
                select coalesce(a.confirmation_id,c.confirmation_id),a.delta_seconds,a.entry_kind='ADJUSTMENT'
                from compensatory_leave_ledger a left join compensatory_leave_ledger c
                  on c.employee_id=a.employee_id and c.entry_no=a.adjustment_source_no and c.entry_kind='CREDIT'
                where a.employee_id=? and a.entry_no=? and (a.entry_kind='CREDIT'
                    or (a.entry_kind='ADJUSTMENT' and c.entry_no is not null))
                """,(r,n) -> new Basis(r.getLong(1),r.getBigDecimal(2),r.getBoolean(3)),employee,input.sourceEntry())
                .stream().findFirst().orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nguồn điều chỉnh."));
        var date = journal.workDate(employee,basis.confirmation());
        var ctx = guard.begin(username,"COMPENSATORY_LEAVE",employee,date,permission,LeaveBalanceService.PROTECTED,true);
        long actorId = ctx.actor().accountId();
        String key = "leave:comp:adjust:"+input.requestKey();
        var replay = jdbc.query("""
                select entry_no,available_after::numeric*60+remainder_after,
                    employee_id=? and actor_id=? and adjustment_source_no=? and delta_seconds=?
                    and evidence_asset_id=? and reason=? from compensatory_leave_ledger where idempotency_key=?
                """,(r,n) -> {
            if (!r.getBoolean(3)) throw new ConflictException("Mã lệnh đã được sử dụng.");
            return new AdjustmentReceipt(r.getLong(1),input.sourceEntry(),input.deltaSeconds(),r.getBigDecimal(2));
        },employee,actorId,input.sourceEntry(),input.deltaSeconds(),input.evidenceAssetId(),input.reason().trim(),key);
        if (!replay.isEmpty()) return replay.getFirst();
        if (!evidence.evidence(input.evidenceAssetId(),actorId))
            throw new BusinessRuleException("Thiếu chứng từ điều chỉnh hợp lệ.");
        journal.lockSource(employee,basis.confirmation());
        var head = journal.lock(employee,null);
        var delta = input.deltaSeconds();
        if (basis.reverse()) {
            if (delta.compareTo(basis.delta().negate())!=0 || Boolean.TRUE.equals(jdbc.queryForObject("""
                    select exists(select from compensatory_leave_ledger where employee_id=? and reverses_entry_no=?)
                    """,Boolean.class,employee,input.sourceEntry())))
                throw new ConflictException("Chỉ được đảo một lần đúng lượng điều chỉnh gốc.");
        } else {
            var remaining = jdbc.queryForObject("""
                    select coalesce(sum(a.delta_seconds),0) from compensatory_leave_ledger a
                    where a.employee_id=? and a.adjustment_source_no=? and a.entry_kind='ADJUSTMENT'
                    and not exists(select from compensatory_leave_ledger r where r.employee_id=a.employee_id
                        and r.reverses_entry_no=a.entry_no)
                    """,BigDecimal.class,employee,input.sourceEntry()).add(basis.delta());
            if (delta.signum()>=0 || remaining.add(delta).signum()<0)
                throw new ConflictException("Chỉ được giảm trong phạm vi nguồn nghỉ bù còn lại.");
        }
        var kind = basis.reverse() ? "REVERSAL" : "ADJUSTMENT";
        journal.append(head,new Entry(employee,actorId,kind,delta,input.reason().trim(),clock.instant(),key,
                null,null,input.evidenceAssetId(),null,null),input.sourceEntry(),basis.reverse() ? input.sourceEntry() : null);
        var after = head.seconds().add(delta);
        guard.audit(ctx,"LEAVE_COMP_"+kind,"CompensatoryLeave",employee,input.reason(),
                Map.of("availableSeconds",head.seconds().toPlainString()),
                Map.of("availableSeconds",after.toPlainString(),"entryNo",Long.toString(head.number()+1),
                        "sourceEntry",input.sourceEntry().toString(),"deltaSeconds",delta.toPlainString(),
                        "evidenceAssetId",input.evidenceAssetId().toString(),"requestKey",input.requestKey().toString()));
        return new AdjustmentReceipt(head.number()+1,input.sourceEntry(),delta,after);
    }

    private final Clock clock;

    @Transactional(readOnly=true)
    public Balance balance(Long employee, String username) {
        var actor = guard.access(username,VIEW);
        if (!auth.canEmployee(actor,VIEW,LeaveBalanceService.PROTECTED,employee,actor.date()))
            throw AuthorizationService.denied();
        return journal.balance(employee);
    }

    @Transactional
    public Receipt credit(Long employee, @NotNull @Valid Credit input, String username) {
        var actor = guard.access(username,CREDIT);
        if (employee.equals(actor.employeeId()) || !auth.canEmployee(actor,CREDIT,LeaveBalanceService.PROTECTED,
                employee,actor.date())) throw AuthorizationService.denied();
        var date = journal.workDate(employee,input.confirmationId());
        var ctx = guard.begin(username,"COMPENSATORY_LEAVE",employee,date,CREDIT,LeaveBalanceService.PROTECTED,true);
        long actorId = ctx.actor().accountId();
        String key = "leave:comp:credit:"+input.requestKey();
        var replay = journal.replay(employee,actorId,input,key);
        if (replay.isPresent()) return replay.get();
        requireEligible(employee,date,ctx);
        if (!evidence.evidence(input.evidenceAssetId(),actorId))
            throw new BusinessRuleException("Cần chứng từ xác nhận của người thực hiện.");
        var source = journal.lockSource(employee,input.confirmationId());
        var head = journal.lock(employee,actorId);
        var now = clock.instant();
        if (source.confirmedAt().isAfter(now)) throw new ConflictException("Chưa tới thời điểm xác nhận OT.");
        var net = journal.posted(source.detail());
        var delta = source.seconds().subtract(net);
        if (delta.signum()<=0 || net.signum()!=0)
            throw new ConflictException("Nguồn OT đã ghi nhận hoặc cần đối soát chênh lệch.");
        var posting = journal.grant(source,employee,actorId,input,key,now);
        journal.append(head,new Entry(employee,actorId,"CREDIT",delta,input.reason().trim(),now,key,
                null,null,input.evidenceAssetId(),source,posting));
        var after = head.seconds().add(delta);
        guard.audit(ctx,"LEAVE_COMPENSATORY_CREDIT","OvertimePosting",posting,input.reason(),
                Map.of("availableSeconds",head.seconds().toPlainString()),
                Map.of("availableSeconds",after.toPlainString(),"creditSeconds",delta.toPlainString(),
                        "detailId",Long.toString(source.detail()),"confirmationId",input.confirmationId().toString(),
                        "policyId",Long.toString(source.policy()),"rate",source.rate().toPlainString(),
                        "evidenceAssetId",input.evidenceAssetId().toString(),"requestKey",input.requestKey().toString()));
        return new Receipt(posting,source.confirmation(),head.number()+1,delta,after);
    }

    void requireEligible(long employee, java.time.LocalDate date, LeavePolicyGuard.Command ctx) {
        var target = em.find(Employee.class,employee);
        em.refresh(target);
        if (ctx.type().getStatus()!=LeaveType.Status.ACTIVE || !eligible(target,date))
            throw new ConflictException("Không đủ căn cứ hưởng nghỉ bù tại ngày OT.");
    }

    boolean eligible(Employee employee, java.time.LocalDate date) {
        return employee.getActualJoinDate()!=null && !date.isBefore(employee.getActualJoinDate())
                && (employee.getTerminationDate()==null || !date.isAfter(employee.getTerminationDate()))
                && !"CONTRACTOR".equals(employee.getEmployeeType().getCode())
                && assignments.findEffective(employee.getId(),date).map(a -> a.getManagementLevel()!=ManagementLevel.CEO).orElse(false);
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public void reserve(long request, long employee, long actor, String reason) {
        var head = journal.lock(employee,null);
        var debit = journal.duration(request,employee).negate();
        journal.append(head,new Entry(employee,actor,"RESERVE",debit,reason,clock.instant(),
                "leave:comp:reserve:"+request,request,null,null,null,null));
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public void settle(long request, long employee, long actor, Command command, LeaveSettlementService.Kind kind) {
        var reservation = journal.reservation(employee,request);
        if (reservation.isEmpty()) return;
        var head = journal.lock(employee,null);
        var amount = kind==LeaveSettlementService.Kind.CONSUME ? BigDecimal.ZERO : reservation.get();
        journal.append(head,new Entry(employee,actor,kind.name(),amount,command.reason().trim(),clock.instant(),
                "leave:comp:"+command.requestKey(),request,command.requestKey(),null,null,null));
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public java.util.List<BalanceEntry> history(Long employee, String username) {
        var actor = guard.access(username, VIEW);
        if (!auth.canEmployee(actor, VIEW, LeaveBalanceService.PROTECTED, employee, actor.date()))
            throw AuthorizationService.denied();
        var rows = journal.history(employee);
        for (var date : rows.stream().map(BalanceEntry::businessDate).distinct().toList())
            if (date == null || !auth.canEmployee(actor, VIEW, LeaveBalanceService.PROTECTED, employee, date))
                throw AuthorizationService.denied();
        return rows;
    }
}
