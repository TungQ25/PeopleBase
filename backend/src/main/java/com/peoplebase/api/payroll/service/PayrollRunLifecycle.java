package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.dto.PayrollRunDtos.*;
import java.util.Objects;

final class PayrollRunLifecycle {
    enum Operation { EXECUTE,RECALCULATE,REVIEW,REJECT,APPROVE }
    private PayrollRunLifecycle() {}

    static void require(Operation operation,Period period,Run run,long revision,int snapshotVersion,Integer runVersion) {
        if(period.revision()!=revision || !Objects.equals(period.snapshotVersion(),snapshotVersion) || period.snapshotId()==null)
            throw conflict();
        if(operation==Operation.EXECUTE) {
            if(!"INPUT_LOCKED".equals(period.status()) || period.currentRunId()!=null || runVersion!=null) throw conflict();
            return;
        }
        if(run==null || !Objects.equals(period.currentRunId(),run.id()) || run.workflowVersion()!=1 || !run.complete()
                || !Objects.equals(runVersion,run.version()) || !Objects.equals(period.snapshotId(),run.snapshotId())) throw conflict();
        boolean valid=switch(operation) {
            case REVIEW -> "CALCULATED".equals(period.status()) && "CALCULATED".equals(run.status());
            case REJECT,APPROVE -> "IN_REVIEW".equals(period.status()) && "IN_REVIEW".equals(run.status());
            case RECALCULATE -> "CALCULATED".equals(period.status()) && "CALCULATED".equals(run.status())
                    || "IN_REVIEW".equals(period.status()) && "IN_REVIEW".equals(run.status());
            default -> false;
        };
        if(!valid) throw conflict();
    }
    private static ConflictException conflict() { return new ConflictException("Trạng thái hoặc phiên bản Run/kỳ/snapshot đã thay đổi hoặc không hợp lệ."); }
}
