package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.*;
import com.peoplebase.api.payroll.repository.*;
import java.math.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Builds a proposed correction from immutable policy/evidence and authoritative replacement sources. */
@Component
@RequiredArgsConstructor
class PayrollCorrectionProjection {
    private final PayrollOfficialWorkCreditService work;
    private final PayrollCompensationCalculator salary;
    private final PayrollEarningsCalculator earnings;
    private final PayrollNetCalculator net;
    private final PayrollOvertimeSourceStore overtime;
    private final PayrollKpiBonusSourceStore bonuses;

    record Computed(PayrollCalculationSnapshot candidate,PayrollNetCalculator.Employee original,PayrollNetCalculator.Employee corrected,
                    CorrectionBasis basis) {}
    Computed compute(PayrollCalculationSnapshot original,Reconcile input,long actor,java.time.Instant at) {
        long employee=input.employeeId();
        var frozen=subset(original,employee);
        var old=calculate(frozen);
        var matched=new HashSet<RateChange>();
        var days=frozen.employees().stream().map(d->{
            var rates=d.rates().stream().map(r->{
                var patches=input.rates().stream().filter(p->p.compensationId()==r.id() && !d.date().isBefore(p.from()) && d.date().isBefore(p.toExclusive())).toList();
                if(patches.size()>1) throw new BusinessRuleException("Khoảng hiệu chỉnh mức tiền bị trùng.");
                if(patches.isEmpty()) return r;
                var p=patches.getFirst();matched.add(p);
                if(p.from().isBefore(original.start()) || p.toExclusive().isAfter(original.end().plusDays(1)) || !p.from().isBefore(p.toExclusive()))
                    throw new BusinessRuleException("Khoảng hiệu chỉnh phải thuộc kỳ nguồn.");
                return new PayrollEmployeeSnapshotStore.Rate(r.id(),r.component(),p.rate(),r.contractId(),
                        p.from(),p.toExclusive(),input.evidenceAssetId(),actor,at);
            }).toList();
            return new PayrollEmployeeSnapshotService.Day(d.employeeId(),d.date(),d.statusPeriodId(),d.placement(),d.planAssignmentId(),d.sourcePolicyVersion(),d.contract(),rates);
        }).toList();
        if(matched.size()!=input.rates().size()) throw new ConflictException("Nguồn mức tiền không thuộc các ngày đã tính của nhân viên.");
        var changed=new PayrollCalculationSnapshot(frozen.format(),frozen.periodCode(),frozen.start(),frozen.end(),frozen.policy(),days,
                frozen.work(),frozen.inputs(),frozen.overtime(),frozen.bonuses(),frozen.mealSchedules());
        var credits=work.calculate(changed);var calculatedSalary=salary.calculate(changed,credits);
        var paid=new ArrayList<PayrollInputSnapshotService.Overtime>();
        var versions=new ArrayList<SourceVersion>();
        var live=overtime.read(employee,original.start(),original.end().plusDays(1));
        for(var group:frozen.overtime()) {
            var selected=new ArrayList<PayrollInputSnapshotService.PaidDetail>();
            for(var source:group.details()) {
                var detail=live.stream().filter(d->d.detailId()==source.detail().detailId()).findFirst().orElseThrow(()->stale("Thiếu nguồn OT hiện hành."));
                var c=detail.current();
                if(c==null || c.blocked() || c.stale()) throw stale("OT chưa có xác nhận hiện hành ổn định.");
                var previous=source.detail().current();
                versions.add(new SourceVersion("PAID_OT",detail.detailId(),previous.id(),previous.version(),c.id(),c.version(),
                        previous.grantId(),c.grantId(),c.status()+"/"+c.outcome()));
                if("CONFIRMED_NO_OVERTIME".equals(c.status()) || "COMPENSATORY_LEAVE".equals(c.outcome())) continue;
                if(!c.livePaidGrant() || c.reversalId()!=null || !"PAID".equals(c.outcome())) throw stale("Thiếu PAID GRANT hợp lệ.");
                selected.add(new PayrollInputSnapshotService.PaidDetail(detail,source.planAssignmentId(),source.contractId(),detail.paidMultiplier()));
            }
            if(selected.isEmpty()) continue;
            var basis=group.basis();
            var earned=calculatedSalary.stream().filter(l->basis.policy().componentCodes().contains(l.component())).map(PayrollCalculationLine::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
            var seconds=PayrollCompensationCalculator.actualSeconds(credits.getFirst().credits());
            if(seconds.signum()<=0) throw stale("Thiếu giờ bình thường cho căn cứ OT.");
            var hourly=earned.multiply(BigDecimal.valueOf(3600)).divide(seconds,0,RoundingMode.HALF_UP);
            paid.add(new PayrollInputSnapshotService.Overtime(employee,new PayrollOvertimeBasisService.Preview(employee,basis.policy(),seconds,earned,hourly,List.of()),List.copyOf(selected)));
        }
        var awards=bonuses.approved(employee,original.periodCode());
        var revised=new ArrayList<PayrollInputSnapshotService.Bonus>();
        for(var b:frozen.bonuses()) {
            var source=awards.stream().filter(a->a.awardId()==b.source().awardId()).findFirst().orElseThrow(()->stale("KPI chưa có phiên bản phê duyệt hiện hành."));
            var amount=bonuses.amount(employee,original.periodCode(),source).orElseThrow(()->stale("Thiếu căn cứ số tiền KPI."));
            if(!amount.componentValid() || !amount.traceValid() || !"VND".equals(amount.currency()) || amount.approved()==null
                    || amount.approved().compareTo(amount.proposed())!=0) throw stale("Nguồn thưởng KPI chưa đủ căn cứ.");
            versions.add(new SourceVersion("KPI_BONUS",source.awardId(),b.source().proposalId(),b.source().proposalVersion(),
                    source.proposalId(),source.proposalVersion(),b.source().approvalDecisionId(),source.approvalDecisionId(),"APPROVED"));
            revised.add(new PayrollInputSnapshotService.Bonus(employee,source,amount.approved(),amount.approved().setScale(0,RoundingMode.HALF_UP)));
        }
        var candidate=new PayrollCalculationSnapshot(changed.format(),changed.periodCode(),changed.start(),changed.end(),changed.policy(),changed.employees(),changed.work(),changed.inputs(),paid,revised,changed.mealSchedules());
        return new Computed(candidate,old,calculate(candidate),new CorrectionBasis(input.evidenceAssetId(),List.copyOf(input.rates()),List.copyOf(versions)));
    }

    private PayrollNetCalculator.Employee calculate(PayrollCalculationSnapshot snapshot) {
        var credits=work.calculate(snapshot);var all=new ArrayList<>(salary.calculate(snapshot,credits));
        all.addAll(earnings.calculate(snapshot,credits,List.copyOf(all)));
        return net.calculate(snapshot,all).employees().getFirst();
    }
    private PayrollCalculationSnapshot subset(PayrollCalculationSnapshot s,long employee) {
        if(s.work().stream().noneMatch(e->e.employeeId()==employee)) throw new ResourceNotFoundException("Nhân viên không thuộc Run nguồn.");
        return new PayrollCalculationSnapshot(s.format(),s.periodCode(),s.start(),s.end(),s.policy(),s.employees().stream().filter(e->e.employeeId()==employee).toList(),
                s.work().stream().filter(e->e.employeeId()==employee).toList(),s.inputs().stream().filter(e->e.employeeId()==employee).toList(),
                s.overtime().stream().filter(e->e.employeeId()==employee).toList(),s.bonuses().stream().filter(e->e.employeeId()==employee).toList(),s.mealSchedules());
    }
    private ConflictException stale(String text) {return new ConflictException(text+" Không được coi nguồn chưa authoritative là 0.");}
}
