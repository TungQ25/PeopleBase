package com.peoplebase.api.payroll.service;

import static com.peoplebase.api.payroll.service.PayrollCompensationCalculator.invalid;
import com.peoplebase.api.payroll.service.PayrollCalculationLine.Source;
import com.peoplebase.api.payroll.dto.PayrollInputDtos.Decision;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class PayrollNetCalculator {
    public record Employee(long employeeId,List<PayrollCalculationLine> items,BigDecimal gross,
                           BigDecimal deductions,BigDecimal net,List<String> reviewIssues) {}
    public record Result(List<Employee> employees,BigDecimal gross,BigDecimal deductions,BigDecimal net) {}

    public Result calculate(PayrollCalculationSnapshot snapshot,List<PayrollCalculationLine> earnings) {
        var population=new TreeSet<Long>();
        snapshot.work().forEach(w->{if(!population.add(w.employeeId())) throw invalid("DUPLICATE_EMPLOYEE");});
        if(population.isEmpty()) throw invalid("NO_PAYROLL_EMPLOYEES");
        var items=new TreeMap<Long,List<PayrollCalculationLine>>();
        var keys=new HashSet<String>();
        for(var line:earnings) {
            if(!population.contains(line.employeeId()) || !"EARNING".equals(line.direction())) throw invalid("INVALID_EARNING_EMPLOYEE_OR_DIRECTION");
            money(line.amount());
            String key=line.employeeId()+"/"+line.component()+"/"+line.source();
            if(!keys.add(key)) throw invalid("DUPLICATE_EARNING_SOURCE");
            items.computeIfAbsent(line.employeeId(),k->new ArrayList<>()).add(line);
        }
        var captured=new HashSet<Long>();
        var manualIds=new HashSet<Long>();
        for(var input:snapshot.inputs()) {
            long employee=input.employeeId();
            var deduction=input.deduction();
            if(!population.contains(employee) || !captured.add(employee) || input.periodId()!=snapshot.policy().periodId()
                    || deduction==null || deduction.versionNo()<=0 || !confirmed(deduction.decision()))
                throw invalid("MISSING_OR_UNCONFIRMED_MANDATORY_DEDUCTIONS");
            var list=items.computeIfAbsent(employee,k->new ArrayList<>());
            var insurance=money(deduction.bhxhAmount()).add(money(deduction.bhytAmount())).add(money(deduction.bhtnAmount()));
            var source=new Source("DEDUCTION",deduction.versionNo(),null,null);
            list.add(deduction(employee,"EMPLOYEE_INSURANCE",insurance,source,
                    "confirmed BHXH + BHYT + BHTN employee amounts; no tax/insurance engine"));
            list.add(deduction(employee,"PERSONAL_INCOME_TAX",money(deduction.pitAmount()),source,
                    "confirmed PIT amount for this employee/period/version; never copied"));
            for(var item:input.manual()) {
                if(!manualIds.add(item.id()) || !confirmed(item.decision()) || !Set.of("PROJECT_BONUS","OTHER_EARNINGS",
                        "ADVANCE_RECOVERY","OTHER_DEDUCTIONS").contains(item.componentCode())) throw invalid("INVALID_OR_DUPLICATE_MANUAL_INPUT");
                money(item.amount());
                if(!Set.of("ADVANCE_RECOVERY","OTHER_DEDUCTIONS").contains(item.componentCode())) continue;
                if("ADVANCE_RECOVERY".equals(item.componentCode()) && item.evidenceAssetId()==null)
                    throw invalid("ADVANCE_EVIDENCE_REQUIRED");
                list.add(deduction(employee,item.componentCode(),item.amount(),new Source("MANUAL",item.id(),null,null),
                        "confirmed authorized amount; exact manual input; unpaid leave already excluded from PWM"));
            }
        }
        if(!captured.equals(population)) throw invalid("MISSING_MANDATORY_DEDUCTIONS");
        var employees=new ArrayList<Employee>();
        for(long employee:population) {
            var rows=items.get(employee);
            if(rows.stream().noneMatch(l->"BASE_SALARY".equals(l.component()))) throw invalid("MISSING_BASE_SALARY_ITEM");
            var gross=rows.stream().filter(l->"EARNING".equals(l.direction())).map(PayrollCalculationLine::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
            var deducted=rows.stream().filter(l->"DEDUCTION".equals(l.direction())).map(PayrollCalculationLine::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
            var net=gross.subtract(deducted);
            var issues=net.signum()<0 ? List.of("NEGATIVE_NET") : net.signum()==0 ? List.of("ZERO_NET_REVIEW_REQUIRED") : List.<String>of();
            employees.add(new Employee(employee,List.copyOf(rows),gross,deducted,net,issues));
        }
        return new Result(List.copyOf(employees),employees.stream().map(Employee::gross).reduce(BigDecimal.ZERO,BigDecimal::add),
                employees.stream().map(Employee::deductions).reduce(BigDecimal.ZERO,BigDecimal::add),
                employees.stream().map(Employee::net).reduce(BigDecimal.ZERO,BigDecimal::add));
    }

    private static PayrollCalculationLine deduction(long employee,String code,BigDecimal amount,Source source,String formula) {
        return new PayrollCalculationLine(employee,code,"DEDUCTION",amount,source,BigDecimal.ONE,amount,null,formula,null,null);
    }
    private static boolean confirmed(Decision decision) {
        return decision!=null && decision.confirmed() && decision.confirmedById()!=null && decision.confirmedAt()!=null
                && decision.enteredAt()!=null && !decision.confirmedAt().isBefore(decision.enteredAt());
    }
    private static BigDecimal money(BigDecimal amount) {
        if(amount==null || amount.signum()<0 || amount.stripTrailingZeros().scale()>0) throw invalid("MISSING_OR_INVALID_VND_AMOUNT");
        return amount;
    }
}
