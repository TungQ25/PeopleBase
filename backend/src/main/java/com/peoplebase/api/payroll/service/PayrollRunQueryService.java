package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Deductions;
import com.peoplebase.api.payroll.dto.PayrollRunDtos.*;
import com.peoplebase.api.payroll.repository.PayrollRunStore;
import com.peoplebase.api.payroll.repository.PayrollIssueStore;
import com.peoplebase.api.payroll.repository.PayrollPayslipStore;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ,propagation=Propagation.REQUIRES_NEW)
public class PayrollRunQueryService {
    private final PayrollRunFoundation access;
    private final PayrollRunStore store;
    private final PayrollIssueStore issues;
    private final PayrollPayslipStore payslips;
    public History history(long period,Integer before,int limit,String username) {
        if(period<=0 || limit<1 || limit>100 || before!=null && before<1) throw new BusinessRuleException("Kỳ, phiên bản hoặc giới hạn không hợp lệ.");
        access.begin(username,PayrollRunFoundation.Action.VIEW,false);
        var context=store.period(period,false);
        access.authorize(username,context,PayrollRunFoundation.Action.VIEW);
        var rows=store.runs(period,null,before,limit+1);
        var selected=List.copyOf(rows.subList(0,Math.min(rows.size(),limit)));
        return new History(context,selected,rows.size()>limit ? selected.getLast().version() : null);
    }
    public Detail detail(long period,int version,String username) {
        if(period<=0 || version<1) throw new BusinessRuleException("Kỳ hoặc phiên bản không hợp lệ.");
        access.begin(username,PayrollRunFoundation.Action.VIEW,false);
        var context=store.period(period,false);
        access.authorize(username,context,PayrollRunFoundation.Action.VIEW);
        var run=store.run(period,version);
        var previous = store.runs(period, null, version, 1).stream().findFirst()
                .map(row -> new RunReference(row.id(), row.version(), row.status(), row.snapshotId(),
                        row.snapshotVersion(), row.complete())).orElse(null);
        Long blocking = run.complete() && (run.current() || run.selected())
                ? issues.countApprovalBlockers(period, run.id()) : null;
        return new Detail(context,run,store.employees(run.id()),store.events(run.id()),store.differences(period,run),
                store.items(run.id()), previous, blocking);
    }

    public EmployeeDetail employee(long period, int version, long employee, String username) {
        if (period < 1 || version < 1 || employee < 1)
            throw new BusinessRuleException("Kỳ, phiên bản hoặc nhân viên không hợp lệ.");
        access.begin(username, PayrollRunFoundation.Action.VIEW, false);
        var context = store.period(period, false);
        access.authorize(username, context, PayrollRunFoundation.Action.VIEW);
        var run = store.run(period, version);
        var saved = payslips.version(period, employee, version);
        List<SalarySegment> segments = saved.complete() ? payslips.calculationSegments(saved) : List.of();
        var work = saved.complete()
                ? payslips.calculationWork(saved, segments.isEmpty() ? null : segments.getFirst().standardMinutes())
                : null;
        List<Deductions> deductions = saved.complete() ? payslips.confirmedDeductions(saved) : List.of();
        return new EmployeeDetail(context, run, new Employee(employee, saved.gross(), saved.deductions(), saved.net()),
                saved.payslipId(), saved.periodStart(), saved.periodEnd(), saved.originalDueDate(),
                work, segments, deductions.size() == 1 ? deductions.getFirst() : null, store.items(run.id(), employee));
    }
}
