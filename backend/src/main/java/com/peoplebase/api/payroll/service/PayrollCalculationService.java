package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.repository.*;
import jakarta.validation.constraints.Positive;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
public class PayrollCalculationService {
    public static final String ENGINE_VERSION="M01/1";
    public record Preview(long periodId,long snapshotId,int snapshotVersion,String engineVersion,String currency,
                          String fingerprint,PayrollNetCalculator.Result result) {}
    private final PayrollCalculationFoundation access;
    private final PayrollCalculationStore snapshots;
    private final PayrollCalculationResultStore store;
    private final PayrollOfficialWorkCreditService work;
    private final PayrollCompensationCalculator compensation;
    private final PayrollEarningsCalculator earnings;
    private final PayrollNetCalculator net;
    private final PayrollFoundation payroll;

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Preview preview(@Positive long period,@Positive int expectedSnapshotVersion,String username) {
        access.begin(username,false);
        var isolation=TransactionSynchronizationManager.getCurrentTransactionIsolationLevel();
        if (isolation==null || isolation!=TransactionDefinition.ISOLATION_REPEATABLE_READ
                && isolation!=TransactionDefinition.ISOLATION_SERIALIZABLE)
            throw new ConflictException("Payroll preview requires a consistent native transaction.");
        return calculate(period,expectedSnapshotVersion,username,false,null).preview();
    }

    private record Computed(Preview preview,PayrollCalculationStore.Captured captured,
                            List<PayrollOfficialWorkCreditService.Employee> credits) {}
    private Computed calculate(long period,int version,String username,boolean write,Long run) {
        var header=store.header(period,write);
        if(!"INPUT_LOCKED".equals(header.status()) || header.snapshotId()==null
                || !Objects.equals(header.snapshotVersion(),version)) throw new ConflictException("Kỳ hoặc phiên bản snapshot không còn đủ điều kiện tính.");
        var captured=snapshots.load(period,header.snapshotId());
        var source=captured.source();
        access.authorize(username,source,write);
        access.verifyEmployees(captured.snapshotId(),source);
        store.verifyFresh(captured.snapshotId(),run,write);
        var official=work.calculate(source);
        var salary=compensation.calculate(source,official);
        var all=new ArrayList<>(salary);
        all.addAll(earnings.calculate(source,official,salary));
        var result=net.calculate(source,all);
        return new Computed(new Preview(period,captured.snapshotId(),version,ENGINE_VERSION,"VND",
                java.util.HexFormat.of().formatHex(captured.fingerprint()),result),captured,official);
    }

    /** M02 creates/locks the Run and owns the complete transaction, including its period transition. */
    @Transactional(propagation=Propagation.MANDATORY)
    public Preview write(@Positive long runId,@Positive int expectedSnapshotVersion,String reason,String username) {
        if(!Objects.equals(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel(),TransactionDefinition.ISOLATION_SERIALIZABLE))
            throw new ConflictException("Ghi kết quả lương cần giao dịch SERIALIZABLE của Run.");
        if(reason==null || reason.isBlank() || reason.strip().length()>2000) throw new BusinessRuleException("Cần lý do từ 1 đến 2000 ký tự.");
        long actor=access.begin(username,true);
        var initial=store.run(runId,false);
        store.header(initial.periodId(),true);
        var run=store.run(runId,true);
        if(run.actorId()!=actor || !ENGINE_VERSION.equals(run.engine()) || !"CALCULATED".equals(run.status()))
            throw new ConflictException("Run không thuộc người tính hoặc không đúng phiên bản engine/trạng thái.");
        var computed=calculate(run.periodId(),expectedSnapshotVersion,username,true,runId);
        if(run.snapshotId()!=computed.captured().snapshotId()) throw new ConflictException("Run không dùng snapshot hiện hành.");
        if(store.completed(runId)) return computed.preview();
        var authority=access.authorize(username,computed.captured().source(),true);
        store.persist(run,computed.captured(),computed.credits(),computed.preview().result());
        if(!authority.equals(access.authorize(username,computed.captured().source(),true)))
            throw com.peoplebase.api.auth.service.AuthorizationService.denied();
        payroll.recordAudit(actor,"PAYROLL_CALCULATION_WRITE","PayrollRun",runId,reason,Map.of(),Map.of(
                "snapshotId",Long.toString(run.snapshotId()),"engineVersion",ENGINE_VERSION,
                "fingerprint",computed.preview().fingerprint(),"permission","payroll.run","grant",authority.runGrant().toString(),
                "employees",Integer.toString(computed.preview().result().employees().size())));
        return computed.preview();
    }
}
