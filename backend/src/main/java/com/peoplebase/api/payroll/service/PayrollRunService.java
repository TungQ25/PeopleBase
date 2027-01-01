package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.dto.PayrollRunDtos.*;
import com.peoplebase.api.payroll.dto.PayrollIssueDtos.Code;
import com.peoplebase.api.payroll.repository.*;
import com.peoplebase.api.payroll.service.PayrollRunFoundation.Action;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.*;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
public class PayrollRunService {
    private final PlatformTransactionManager transactions;
    private final PayrollRunFoundation access;
    private final PayrollRunStore store;
    private final PayrollCommandStore commands;
    private final PayrollCalculationService calculations;
    private final PayrollIssueStore issues;
    private final PayrollFoundation payroll;
    private final PayrollInputLockService inputLocks;
    private final PayrollCalculationStore snapshots;
    private final PayrollCalculationFoundation sourceChecks;
    private final PayrollCalculationResultStore calculated;
    private final PayrollApproverResolver approvers;
    private final PayrollPolicyDecision decisions;
    private final java.time.Clock clock;

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Decision decision(@Positive long period,@Positive int version,@NotNull DecisionAction action,String username) {
        var permission=action==DecisionAction.APPROVE?Action.APPROVE:Action.REVIEW;
        long actor=access.begin(username,permission,false);
        var header=store.period(period,false);
        access.authorize(username,header,permission);
        var run=store.run(period,version);
        PayrollRunLifecycle.require(PayrollRunLifecycle.Operation.valueOf(action.name()),header,run,
                header.revision(),run.snapshotVersion(),version);
        boolean independent=action!=DecisionAction.APPROVE || store.independent(run.id(),actor);
        if(action!=DecisionAction.REJECT && independent) verifySources(header,run,false);
        Long blockers=action==DecisionAction.APPROVE?issues.countApprovalBlockers(period,run.id(),independent):null;
        return new Decision(header,run,action,store.snapshotFingerprint(run.snapshotId()),independent,blockers);
    }

    public Receipt approve(@Positive long period,@NotNull @Valid Change input,String username) {
        try {
            try { return serial().execute(s->approveLocked(period,input,username)); }
            catch(BlockedSource ex) { return serial().execute(s->recordApprovalBlocked(period,input,username,ex.getMessage())); }
        } catch(ConcurrencyFailureException ex) { throw new ConflictException("Run hoặc nguồn đang thay đổi; kiểm tra lại phiên bản."); }
    }
    private Receipt approveLocked(long period,Change input,String username) {
        store.reserve(); long actor=access.begin(username,Action.APPROVE,true);
        var header=store.period(period,true); var authority=access.authorize(username,header,Action.APPROVE);
        var replay=commands.replay(input.requestKey(),period,actor,"APPROVE",input,Receipt.class);
        if(replay.isPresent()) return replay.get();
        var run=store.run(period,input.expectedRunVersion());
        PayrollRunLifecycle.require(PayrollRunLifecycle.Operation.APPROVE,header,run,input.expectedRevision(),input.expectedSnapshotVersion(),input.expectedRunVersion());
        if(!store.independent(run.id(),actor)) throw new BusinessRuleException("Người duyệt phải độc lập với người chuẩn bị input, chạy, review và không có phiếu của chính mình.");
        if(input.evidenceAssetId()==null || !decisions.lockDecision(input.evidenceAssetId(),actor,clock.instant()))
            throw new BusinessRuleException("Phê duyệt cần chứng từ quyết định lương hợp lệ thuộc người duyệt.");
        try { verifySources(header,run,true); } catch(ConflictException ex) { throw new BlockedSource(ex.getMessage()); }
        issues.eligibleApprover(period,run.id(),actor,"Independent approver revalidated with complete current authority");
        if(issues.blocks(period,run.id(),"APPROVAL")) {
            var blocked=receipt(header,run,false,"UNRESOLVED_ISSUES");
            store.event(period,run.id(),"APPROVE_BLOCKED",actor,input.reason().strip()); audit(authority,run.id(),"APPROVE_BLOCKED",input.reason(),header);
            commands.record(input.requestKey(),period,actor,"APPROVE",input,blocked); return blocked;
        }
        store.approve(run,authority,input.evidenceAssetId());
        var updated=store.transition(header,"APPROVED",run.id(),run.id());
        store.event(period,run.id(),"APPROVE",actor,input.reason().strip()); audit(authority,run.id(),"APPROVE",input.reason(),updated);
        var result=receipt(updated,run,true,null); commands.record(input.requestKey(),period,actor,"APPROVE",input,result); return result;
    }
    private Receipt recordApprovalBlocked(long period,Change input,String username,String message) {
        store.reserve(); long actor=access.begin(username,Action.APPROVE,true);
        var header=store.period(period,true); var authority=access.authorize(username,header,Action.APPROVE);
        var replay=commands.replay(input.requestKey(),period,actor,"APPROVE",input,Receipt.class);
        if(replay.isPresent()) return replay.get();
        var run=store.run(period,input.expectedRunVersion());
        PayrollRunLifecycle.require(PayrollRunLifecycle.Operation.APPROVE,header,run,input.expectedRevision(),input.expectedSnapshotVersion(),input.expectedRunVersion());
        if(!store.independent(run.id(),actor)) throw new BusinessRuleException("Người duyệt không độc lập.");
        issues.system(period,run.id(),null,Code.SOURCE_STALE,message,actor,input.reason().strip());
        store.event(period,run.id(),"APPROVE_BLOCKED",actor,input.reason().strip()); audit(authority,run.id(),"APPROVE_BLOCKED",input.reason(),header);
        var result=receipt(header,run,false,"SOURCE_STALE"); commands.record(input.requestKey(),period,actor,"APPROVE",input,result); return result;
    }

    public Receipt review(@Positive long period,@NotNull @Valid Change input,String username) {
        try {
            try { return serial().execute(s->reviewLocked(period,input,username)); }
            catch(BlockedSource ex) { return serial().execute(s->recordReviewBlocked(period,input,username,ex.getMessage())); }
        } catch(ConcurrencyFailureException ex) { throw new ConflictException("Run hoặc nguồn đang thay đổi; kiểm tra lại phiên bản."); }
    }
    private Receipt reviewLocked(long period,Change input,String username) {
        store.reserve(); long actor=access.begin(username,Action.REVIEW,true);
        var header=store.period(period,true); var authority=access.authorize(username,header,Action.REVIEW);
        var replay=commands.replay(input.requestKey(),period,actor,"REVIEW",input,Receipt.class);
        if(replay.isPresent()) return replay.get();
        if(input.evidenceAssetId()!=null) throw new BusinessRuleException("Chứng từ duyệt chỉ dùng cho lệnh approval.");
        var run=store.run(period,input.expectedRunVersion());
        PayrollRunLifecycle.require(PayrollRunLifecycle.Operation.REVIEW,header,run,input.expectedRevision(),input.expectedSnapshotVersion(),input.expectedRunVersion());
        try { verifySources(header,run,true); } catch(ConflictException ex) { throw new BlockedSource(ex.getMessage()); }
        store.review(run,actor);
        var updated=store.transition(header,"IN_REVIEW",run.id(),null);
        boolean available=approvers.available(header,run,actor);
        if(!available) issues.system(period,run.id(),null,Code.NO_ELIGIBLE_APPROVER,
                "No independent approver covers the complete period and protected sources",actor,input.reason().strip());
        store.event(period,run.id(),"REVIEW",actor,input.reason().strip()); audit(authority,run.id(),"REVIEW",input.reason(),updated);
        var result=receipt(updated,run,true,available?null:"NO_ELIGIBLE_APPROVER"); commands.record(input.requestKey(),period,actor,"REVIEW",input,result); return result;
    }
    private Receipt recordReviewBlocked(long period,Change input,String username,String message) {
        store.reserve(); long actor=access.begin(username,Action.REVIEW,true);
        var header=store.period(period,true); var authority=access.authorize(username,header,Action.REVIEW);
        var replay=commands.replay(input.requestKey(),period,actor,"REVIEW",input,Receipt.class);
        if(replay.isPresent()) return replay.get();
        var run=store.run(period,input.expectedRunVersion());
        PayrollRunLifecycle.require(PayrollRunLifecycle.Operation.REVIEW,header,run,input.expectedRevision(),input.expectedSnapshotVersion(),input.expectedRunVersion());
        issues.system(period,run.id(),null,Code.SOURCE_STALE,message,actor,input.reason().strip());
        store.event(period,run.id(),"REVIEW_BLOCKED",actor,input.reason().strip()); audit(authority,run.id(),"REVIEW_BLOCKED",input.reason(),header);
        var result=receipt(header,run,false,"SOURCE_STALE"); commands.record(input.requestKey(),period,actor,"REVIEW",input,result); return result;
    }
    public Receipt reject(@Positive long period,@NotNull @Valid Change input,String username) {
        try { return serial().execute(s->{
            store.reserve(); long actor=access.begin(username,Action.REVIEW,true);
            var header=store.period(period,true); var authority=access.authorize(username,header,Action.REVIEW);
            var replay=commands.replay(input.requestKey(),period,actor,"REJECT",input,Receipt.class);
            if(replay.isPresent()) return replay.get();
            if(input.evidenceAssetId()!=null) throw new BusinessRuleException("Chứng từ duyệt chỉ dùng cho lệnh approval.");
            var run=store.run(period,input.expectedRunVersion());
            PayrollRunLifecycle.require(PayrollRunLifecycle.Operation.REJECT,header,run,input.expectedRevision(),input.expectedSnapshotVersion(),input.expectedRunVersion());
            store.supersede(run);
            var updated=store.transition(header,"INPUT_LOCKED",null,null);
            store.event(period,run.id(),"REJECT",actor,input.reason().strip()); audit(authority,run.id(),"REJECT",input.reason(),updated);
            var result=receipt(updated,run,true,null); commands.record(input.requestKey(),period,actor,"REJECT",input,result); return result;
        }); } catch(ConcurrencyFailureException ex) { throw new ConflictException("Run hoặc nguồn đang thay đổi; kiểm tra lại phiên bản."); }
    }
    private void verifySources(Period period,Run run,boolean lock) {
        var captured=snapshots.loadCurrent(period.periodId(),run.snapshotId());
        sourceChecks.verifyEmployees(captured.snapshotId(),captured.source());
        calculated.verifyFresh(run.snapshotId(),run.id(),lock);
    }

    public Receipt recalculate(@Positive long period,@NotNull @Valid Change input,String username) {
        try { return serial().execute(s->{
            store.reserve();
            long actor=access.begin(username,Action.RECALCULATE,true);
            var header=store.period(period,true);
            var authority=access.authorize(username,header,Action.RECALCULATE);
            var replay=commands.replay(input.requestKey(),period,actor,"RECALCULATE",input,Receipt.class);
            if(replay.isPresent()) return replay.get();
            if(input.evidenceAssetId()!=null) throw new BusinessRuleException("Chứng từ duyệt chỉ dùng cho lệnh approval.");
            var run=store.run(period,input.expectedRunVersion());
            PayrollRunLifecycle.require(PayrollRunLifecycle.Operation.RECALCULATE,header,run,input.expectedRevision(),input.expectedSnapshotVersion(),input.expectedRunVersion());
            store.supersede(run);
            store.transition(header,"INPUT_LOCKED",null,null);
            inputLocks.change(period,PayrollInputLockFoundation.Action.UNLOCK,
                    new com.peoplebase.api.payroll.dto.PayrollInputLockDtos.Change(input.expectedSnapshotVersion(),input.reason()),username);
            var updated=store.period(period,false);
            store.event(period,run.id(),"RECALCULATE",actor,input.reason().strip());
            audit(authority,run.id(),"RECALCULATE",input.reason(),updated);
            var result=receipt(updated,run,true,null);
            commands.record(input.requestKey(),period,actor,"RECALCULATE",input,result); return result;
        }); } catch(ConcurrencyFailureException ex) { throw new ConflictException("Run hoặc nguồn đang thay đổi; kiểm tra phiên bản và thử lại."); }
    }

    public Receipt execute(@Positive long period,@NotNull @Valid Execute input,String username) {
        try {
            try { return serial().execute(s->executeLocked(period,input,username)); }
            catch(BlockedSource ex) { return serial().execute(s->recordBlocked(period,input,username,ex.getMessage())); }
        }
        catch(ConcurrencyFailureException ex) { throw new ConflictException("Kỳ hoặc nguồn đang thay đổi; kiểm tra phiên bản và thử lại toàn lệnh."); }
        catch(org.springframework.jdbc.UncategorizedSQLException ex) {
            if("55P03".equals(ex.getSQLException().getSQLState())) throw new ConflictException("Kỳ đang có lệnh khác; kiểm tra phiên bản và thử lại.");
            throw ex;
        }
    }
    private Receipt executeLocked(long period,Execute input,String username) {
        store.reserve();
        long actor=access.begin(username,Action.RUN,true);
        var header=store.period(period,true);
        var authority=access.authorize(username,header,Action.RUN);
        var replay=commands.replay(input.requestKey(),period,actor,"EXECUTE",input,Receipt.class);
        if(replay.isPresent()) return replay.get();
        PayrollRunLifecycle.require(PayrollRunLifecycle.Operation.EXECUTE,header,null,input.expectedRevision(),input.expectedSnapshotVersion(),null);
        issues.retryCalculation(period,actor,"Revalidate sources for a new Run attempt");
        var run=store.create(header,actor);
        PayrollCalculationService.Preview result;
        try { result=calculations.write(run.id(),input.expectedSnapshotVersion(),input.reason(),username); }
        catch(ConflictException ex) { throw new BlockedSource(ex.getMessage()); }
        var updated=store.transition(header,"CALCULATED",run.id(),null);
        store.event(period,run.id(),"EXECUTE",actor,input.reason().strip());
        for(var employee:result.result().employees()) for(String code:employee.reviewIssues())
            issues.system(period,run.id(),employee.employeeId(),Code.valueOf(code),code,actor,"Calculation requires review");
        audit(authority,run.id(),"EXECUTE",input.reason(),updated);
        var receipt=receipt(updated,run,true,null);
        commands.record(input.requestKey(),period,actor,"EXECUTE",input,receipt); return receipt;
    }
    private Receipt recordBlocked(long period,Execute input,String username,String message) {
        store.reserve();
        long actor=access.begin(username,Action.RUN,true);
        var header=store.period(period,true);
        var authority=access.authorize(username,header,Action.RUN);
        var replay=commands.replay(input.requestKey(),period,actor,"EXECUTE",input,Receipt.class);
        if(replay.isPresent()) return replay.get();
        PayrollRunLifecycle.require(PayrollRunLifecycle.Operation.EXECUTE,header,null,input.expectedRevision(),input.expectedSnapshotVersion(),null);
        issues.system(period,null,null,Code.CALCULATION_BLOCKED,message,actor,input.reason().strip());
        store.event(period,null,"EXECUTE_BLOCKED",actor,input.reason().strip());
        payroll.recordAudit(actor,"PAYROLL_RUN_BLOCKED","PayrollPeriod",period,input.reason(),Map.of(),Map.of("code","CALCULATION_BLOCKED",
                "permission",authority.action().permission,"grant",authority.grant().toString()));
        var receipt=receipt(header,null,false,"CALCULATION_BLOCKED");
        commands.record(input.requestKey(),period,actor,"EXECUTE",input,receipt); return receipt;
    }
    private TransactionTemplate serial() {
        var tx=new TransactionTemplate(transactions); tx.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE); return tx;
    }
    private static final class BlockedSource extends RuntimeException { BlockedSource(String message) { super(message); } }
    private Receipt receipt(Period period,Run run,boolean accepted,String blocker) {
        return new Receipt(period.periodId(),period.status(),period.revision(),run==null?null:run.id(),run==null?null:run.version(),
                period.snapshotId()==null && run!=null ? run.snapshotId() : period.snapshotId(),
                period.snapshotVersion()==null && run!=null ? run.snapshotVersion() : period.snapshotVersion(),accepted,blocker);
    }
    private void audit(PayrollRunFoundation.Authority authority,long run,String action,String reason,Period period) {
        var values=new LinkedHashMap<String,String>(Map.of(
                "periodId",Long.toString(period.periodId()),"revision",Long.toString(period.revision()),
                "permission",authority.action().permission,"grant",authority.grant().toString()));
        if(authority.protectedGrant()!=null) values.put("protectedGrant",authority.protectedGrant().toString());
        payroll.recordAudit(authority.actorId(),"PAYROLL_RUN_"+action,"PayrollRun",run,reason,Map.of(),values);
    }
}
