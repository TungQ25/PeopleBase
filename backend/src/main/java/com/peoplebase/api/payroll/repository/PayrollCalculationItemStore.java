package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.service.PayrollCalculationLine;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.*;

@Repository
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
public class PayrollCalculationItemStore {
    private final JdbcTemplate jdbc;

    /** Append to payslips already created by the owning Run transaction. */
    public List<Long> append(long run,List<PayrollCalculationLine> lines) {
        var ids=new ArrayList<Long>();
        for(var line:lines) {
            var source=line.source();
            var references=jdbc.queryForList("""
                    select s.id from payroll_source_references s join payroll_runs r on r.snapshot_id=s.snapshot_id
                    where r.id=? and s.employee_id=? and s.source_kind=?
                      and case s.source_kind when 'COMPENSATION' then s.compensation_id
                          when 'PAID_OT' then s.ot_detail_id when 'KPI_BONUS' then s.bonus_proposal_id
                          when 'MANUAL' then s.manual_input_id when 'DEDUCTION' then s.deduction_version_no::bigint end=?
                      and (s.source_kind<>'COMPENSATION' or s.compensation_span=daterange(?::date,?::date,'[)'))
                    """,Long.class,run,line.employeeId(),source.kind(),source.id(),source.from(),source.toExclusive());
            if(references.size()!=1) throw new ConflictException("Không có duy nhất tham chiếu nguồn khoản lương trong snapshot.");
            long ref=references.getFirst();
            var inserted=jdbc.queryForList("""
                    insert into payroll_items(payslip_id,run_id,period_id,snapshot_id,employee_id,component_code,
                        direction,amount,source_reference_id,source_kind,basis_quantity,basis_rate,ot_multiplier,calculation_note)
                    select p.id,p.run_id,p.period_id,p.snapshot_id,p.employee_id,?,?,?,?,?,?,?,?,?
                    from payroll_payslips p join payroll_runs r on r.id=p.run_id join payroll_periods q on q.id=r.period_id
                    where r.id=? and p.employee_id=? and r.status='CALCULATED' and q.status='INPUT_LOCKED'
                        and q.input_snapshot_id=r.snapshot_id
                        and not exists(select from payroll_calculation_receipts c where c.run_id=r.id)
                    returning id
                    """,Long.class,line.component(),line.direction(),line.amount(),ref,source.kind(),line.quantity(),
                    line.rate(),line.multiplier(),line.formula(),run,line.employeeId());
            if(inserted.size()!=1) throw new ConflictException("Run hoặc phiếu lương không còn đủ điều kiện ghi kết quả.");
            long item=inserted.getFirst();
            ids.add(item);
            if("BASE_SALARY".equals(line.component())) {
                if(line.standardPeriodMinutes()==null || line.payableSegmentMinutes()==null)
                    throw new ConflictException("Thiếu mẫu số hoặc phút hưởng lương của khoảng lương.");
                jdbc.update("""
                        insert into payroll_salary_segments(item_id,run_id,period_id,employee_id,source_reference_id,
                            compensation_id,segment_span,standard_period_minutes,payable_segment_minutes,amount)
                        select i.id,i.run_id,i.period_id,i.employee_id,?, ?,daterange(?,?,'[)'),?,?,?
                        from payroll_items i where i.id=?
                        """,ref,source.id(),source.from(),source.toExclusive(),line.standardPeriodMinutes(),
                        line.payableSegmentMinutes(),line.amount(),item);
            }
        }
        return List.copyOf(ids);
    }
}
