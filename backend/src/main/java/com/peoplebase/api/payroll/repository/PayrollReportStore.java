package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.dto.PayrollReportDtos.*;
import com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Deductions;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.*;

@Repository
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
public class PayrollReportStore {
    private final JdbcTemplate jdbc;
    public Header header(long period) {
        return jdbc.query("""
                select p.id,p.code,to_char(p.start_date,'YYYY-MM'),r.id,r.version_no,s.version_no from payroll_periods p
                join payroll_runs r on r.id=p.selected_run_id and r.status='APPROVED' and r.workflow_version=1
                join payroll_source_snapshots s on s.id=r.snapshot_id join payroll_calculation_receipts c on c.run_id=r.id where p.id=?
                """,(rs,n)->new Header(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getLong(4),rs.getInt(5),rs.getInt(6),"VND"),period)
                .stream().findFirst().orElseThrow(()->new ConflictException("Báo cáo cần Run đầy đủ đã duyệt và được chọn."));
    }
    public List<Long> targets(long period,Long employee) {
        return jdbc.queryForList("""
                select s.employee_id from payroll_payslips s join payroll_periods p on p.id=s.period_id and p.selected_run_id=s.run_id
                where p.id=? and (?::bigint is null or s.employee_id=?) order by s.employee_id
                """,Long.class,period,employee,employee);
    }
    public Totals totals(long run,Long employee) {
        return jdbc.queryForObject("""
                select count(*),coalesce(sum(s.gross_amount),0),coalesce(sum(s.deduction_amount),0),coalesce(sum(s.net_amount),0),
                    coalesce(sum(o.outstanding_amount),0) from payroll_payslips s join payroll_outstanding_salaries o on o.payslip_id=s.id
                where s.run_id=? and (?::bigint is null or s.employee_id=?)
                """,(rs,n)->new Totals(rs.getLong(1),rs.getBigDecimal(2),rs.getBigDecimal(3),rs.getBigDecimal(4),rs.getBigDecimal(5)),run,employee,employee);
    }
    public List<Component> components(long run,Long employee) {
        return jdbc.query("""
                select component_code,direction,sum(amount) from payroll_items where run_id=? and (?::bigint is null or employee_id=?)
                group by component_code,direction order by component_code,direction
                """,(rs,n)->new Component(rs.getString(1),rs.getString(2),rs.getBigDecimal(3)),run,employee,employee);
    }
    public Deductions confirmedDeductionTotals(long run,Long employee,long expectedEmployees) {
        if(expectedEmployees==0) return null;
        return jdbc.queryForObject("""
                select count(*),count(distinct s.employee_id),sum(d.bhxh_amount),sum(d.bhyt_amount),sum(d.bhtn_amount),sum(d.pit_amount)
                from payroll_payslips s
                join payroll_source_references x on x.snapshot_id=s.snapshot_id and x.employee_id=s.employee_id and x.source_kind='DEDUCTION'
                join payroll_deduction_inputs d on d.period_id=x.period_id and d.employee_id=x.employee_id
                    and d.version_no=x.deduction_version_no and d.confirmed
                where s.run_id=? and (?::bigint is null or s.employee_id=?)
                """,(rs,n)->rs.getLong(1)==expectedEmployees && rs.getLong(2)==expectedEmployees
                ? new Deductions(rs.getBigDecimal(3),rs.getBigDecimal(4),rs.getBigDecimal(5),rs.getBigDecimal(6)) : null,
                run,employee,employee);
    }
    public List<Employee> employees(long run,Long employee,Long after,int limit) {
        return jdbc.query("""
                select s.id,s.employee_id,e.employee_code,s.gross_amount,s.deduction_amount,s.net_amount,o.outstanding_amount,o.settlement_status,
                    d.bhxh_amount,d.bhyt_amount,d.bhtn_amount,d.pit_amount
                from payroll_payslips s join employees e on e.id=s.employee_id join payroll_outstanding_salaries o on o.payslip_id=s.id
                join payroll_source_references x on x.snapshot_id=s.snapshot_id and x.employee_id=s.employee_id and x.source_kind='DEDUCTION'
                join payroll_deduction_inputs d on d.period_id=x.period_id and d.employee_id=x.employee_id and d.version_no=x.deduction_version_no and d.confirmed
                where s.run_id=? and (?::bigint is null or s.employee_id=?) and (?::bigint is null or s.employee_id>?)
                order by s.employee_id limit ?
                """,(rs,n)->new Employee(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getBigDecimal(4),rs.getBigDecimal(5),rs.getBigDecimal(6),
                    rs.getBigDecimal(7),rs.getString(8),new Deductions(rs.getBigDecimal(9),rs.getBigDecimal(10),rs.getBigDecimal(11),rs.getBigDecimal(12)),List.of()),
                run,employee,employee,after,after,limit).stream().map(e->new Employee(e.payslipId(),e.employeeId(),e.employeeCode(),e.gross(),e.deductions(),
                    e.net(),e.outstanding(),e.settlementStatus(),e.confirmedDeductions(),components(run,e.employeeId()))).toList();
    }
}
