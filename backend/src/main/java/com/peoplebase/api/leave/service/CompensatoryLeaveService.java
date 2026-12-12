package com.peoplebase.api.leave.service;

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
    private static final String CREDIT = "leave.credit_compensatory";
    private static final String VIEW = "leave.view_compensatory";
    private final LeavePolicyGuard guard;
    private final AuthorizationService auth;
    private final CompensatoryJournal journal;
    private final LeaveBalanceJournal evidence;
    private final EmployeeAssignmentRepository assignments;
    private final EntityManager em;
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
        var target = em.find(Employee.class,employee);
        em.refresh(target);
        if (ctx.type().getStatus()!=LeaveType.Status.ACTIVE || target.getActualJoinDate()==null
                || date.isBefore(target.getActualJoinDate())
                || target.getTerminationDate()!=null && date.isAfter(target.getTerminationDate())
                || "CONTRACTOR".equals(target.getEmployeeType().getCode())
                || assignments.findEffective(employee,date).map(a -> a.getManagementLevel()==ManagementLevel.CEO).orElse(true))
            throw new ConflictException("Không đủ căn cứ hưởng nghỉ bù tại ngày OT.");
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
}
