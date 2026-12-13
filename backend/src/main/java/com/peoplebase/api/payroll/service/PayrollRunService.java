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
                period.snapshotId(),period.snapshotVersion(),accepted,blocker);
    }
    private void audit(PayrollRunFoundation.Authority authority,long run,String action,String reason,Period period) {
        payroll.recordAudit(authority.actorId(),"PAYROLL_RUN_"+action,"PayrollRun",run,reason,Map.of(),Map.of(
                "periodId",Long.toString(period.periodId()),"revision",Long.toString(period.revision()),
                "permission",authority.action().permission,"grant",authority.grant().toString()));
    }
}
