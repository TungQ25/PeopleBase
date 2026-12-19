package com.peoplebase.api.payroll.service;

import static com.peoplebase.api.payroll.service.PayrollCompensationCalculator.invalid;
import com.peoplebase.api.payroll.service.PayrollCalculationLine.Source;
import java.math.*;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class PayrollEarningsCalculator {
    public List<PayrollCalculationLine> calculate(PayrollCalculationSnapshot snapshot,
            List<PayrollOfficialWorkCreditService.Employee> credits,List<PayrollCalculationLine> compensation) {
        var work=credits.stream().collect(Collectors.toMap(PayrollOfficialWorkCreditService.Employee::employeeId,e->e));
        var lines=new ArrayList<PayrollCalculationLine>();
        var details=new HashSet<Long>();
        var otEmployees=new HashSet<Long>();
        for(var overtime:snapshot.overtime()) {
            long employee=overtime.employeeId();
            if(!otEmployees.add(employee) || !work.containsKey(employee)) throw invalid("OT_EMPLOYEE_MISMATCH");
            var credit=work.get(employee);
            if(credit.credits().stream().map(c->c.allocation().evidence()).filter(Objects::nonNull)
                    .anyMatch(e->"INCOMPLETE".equals(e.attendance().completion()))) throw invalid("OT_ACTUAL_HOURS_UNRESOLVED");
            var policy=overtime.basis().policy();
            if(policy.periodId()!=snapshot.policy().periodId() || policy.policyId()!=snapshot.policy().policyId()
                    || policy.basisId()!=snapshot.policy().basisId() || policy.basisVersion()!=snapshot.policy().basisVersion()
                    || policy.componentCodes().isEmpty() || new HashSet<>(policy.componentCodes()).size()!=policy.componentCodes().size())
                throw invalid("OT_BASIS_POLICY_MISMATCH");
            var selected=compensation.stream().filter(l->l.employeeId()==employee && policy.componentCodes().contains(l.component())).toList();
            var earned=selected.stream().map(PayrollCalculationLine::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
            var seconds=PayrollCompensationCalculator.actualSeconds(credit.credits());
            if(seconds.signum()<=0 || selected.isEmpty()) throw invalid("OT_ACTUAL_HOURS_ZERO_OR_BASIS_MISSING");
            var hourly=earned.multiply(BigDecimal.valueOf(3600)).divide(seconds,0,RoundingMode.HALF_UP);
            var preview=overtime.basis();
            if(preview.employeeId()!=employee || !preview.blockers().isEmpty()
                    || !equal(seconds,preview.actualSeconds()) || !equal(earned,preview.earnedAmount())
                    || !equal(hourly,preview.hourlyRate())) throw invalid("OT_BASIS_DIFFERS_FROM_OFFICIAL_COMPONENTS");
            for(var paid:overtime.details()) {
                var detail=paid.detail();
                var confirmed=detail.current();
                var date=snapshot.employees().stream().filter(d->d.employeeId()==employee && d.date().equals(detail.workDate()))
                        .findFirst().orElseThrow(()->invalid("OT_ELIGIBILITY_MISMATCH"));
                if(!details.add(detail.detailId()) || confirmed==null || !"CONFIRMED".equals(confirmed.status())
                        || !"PAID".equals(confirmed.outcome()) || confirmed.seconds()==null || confirmed.seconds().signum()<=0
                        || !confirmed.livePaidGrant() || confirmed.grantId()==null || confirmed.reversalId()!=null
                        || confirmed.blocked() || confirmed.stale() || paid.multiplier()==null || paid.multiplier().signum()<=0
                        || !equal(paid.multiplier(),detail.paidMultiplier()) || date.planAssignmentId()!=paid.planAssignmentId()
                        || date.contract().id()!=paid.contractId() || "CEO".equals(date.placement().level())
                        || !date.placement().employeeType().equals(detail.employeeType())) throw invalid("INVALID_OR_DUPLICATE_PAID_OT");
                var amount=paidOvertimeAmount(confirmed.seconds(), hourly, paid.multiplier());
                lines.add(new PayrollCalculationLine(employee,"OVERTIME_PAY","EARNING",amount,
                        new Source("PAID_OT",detail.detailId(),null,null),confirmed.seconds(),hourly,paid.multiplier(),
                        "confirmed seconds / 3600 * HALF_UP(month earned * 3600 / actual normal seconds) * multiplier; HALF_UP VND"
                                + "; month earned="+earned+"; actual normal seconds="+seconds,null,null));
            }
        }
        var awards=new HashSet<Long>();
        for(var bonus:snapshot.bonuses()) {
            var source=bonus.source();
            if(!work.containsKey(bonus.employeeId()) || !awards.add(source.awardId()) || !source.regular()
                    || source.resigned() || !source.policyValid() || !source.tierValid() || bonus.approvedAmount()==null
                    || bonus.approvedAmount().signum()<0) throw invalid("INVALID_OR_DUPLICATE_KPI_BONUS");
            var amount=bonus.approvedAmount().setScale(0,RoundingMode.HALF_UP);
            if(!equal(amount,bonus.previewVnd())) throw invalid("KPI_APPROVED_AMOUNT_MISMATCH");
            lines.add(new PayrollCalculationLine(bonus.employeeId(),"KPI_BONUS","EARNING",amount,
                    new Source("KPI_BONUS",source.proposalId(),null,null),BigDecimal.ONE,bonus.approvedAmount(),null,
                    "approved_amount; HALF_UP VND; no work-credit proration; award="+source.awardId()
                            +"; proposal version="+source.proposalVersion(),null,null));
        }
        var manual=new HashSet<Long>();
        for(var input:snapshot.inputs()) for(var item:input.manual()) {
            if(!work.containsKey(input.employeeId()) || input.periodId()!=snapshot.policy().periodId()
                    || !manual.add(item.id()) || !item.decision().confirmed()) throw invalid("INVALID_OR_DUPLICATE_MANUAL_SOURCE");
            if(!Set.of("PROJECT_BONUS","OTHER_EARNINGS","ADVANCE_RECOVERY","OTHER_DEDUCTIONS").contains(item.componentCode()))
                throw invalid("UNSUPPORTED_MANUAL_COMPONENT");
            if(!Set.of("PROJECT_BONUS","OTHER_EARNINGS").contains(item.componentCode())) continue;
            if(item.amount()==null || item.amount().signum()<0 || item.amount().stripTrailingZeros().scale()>0
                    || "OTHER_EARNINGS".equals(item.componentCode()) && item.evidenceAssetId()==null)
                throw invalid("INVALID_MANUAL_EARNING_AMOUNT_OR_EVIDENCE");
            lines.add(new PayrollCalculationLine(input.employeeId(),item.componentCode(),"EARNING",item.amount(),
                    new Source("MANUAL",item.id(),null,null),BigDecimal.ONE,item.amount(),null,
                    "confirmed approved one-time input; exact source/version; no proration",null,null));
        }
        return List.copyOf(lines);
    }

    static BigDecimal paidOvertimeAmount(BigDecimal seconds, BigDecimal hourly, BigDecimal multiplier) {
        return seconds.multiply(hourly).multiply(multiplier).divide(BigDecimal.valueOf(3600), 0, RoundingMode.HALF_UP);
    }

    private static boolean equal(BigDecimal a,BigDecimal b) { return a!=null && b!=null && a.compareTo(b)==0; }
}
