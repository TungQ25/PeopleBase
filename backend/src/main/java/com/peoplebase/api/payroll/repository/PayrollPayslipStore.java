package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.dto.PayrollPayslipDtos.*;
import com.peoplebase.api.payroll.dto.PayrollRunDtos.SalarySegment;
import com.peoplebase.api.payroll.dto.PayrollRunDtos.WorkSummary;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.*;

@Repository
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
public class PayrollPayslipStore {
    private final JdbcTemplate jdbc;
    public List<Version> versions(long period,long employee,Integer version,Integer before,int limit) {
        return versions(period,employee,version,before,limit,false);
    }
    public List<Version> publishedVersions(long period,long employee,Integer version,Integer before,int limit) {
        return versions(period,employee,version,before,limit,true);
    }
    private List<Version> versions(long period,long employee,Integer version,Integer before,int limit,boolean publishedOnly) {
        return jdbc.query("""
                select s.id,p.id,p.code,s.employee_id,r.id,r.version_no,x.version_no,r.status,p.selected_run_id=r.id,
                    (r.workflow_version=1 and c.run_id is not null),p.start_date,p.end_date,s.original_due_date,
                    s.gross_amount,s.deduction_amount,s.net_amount
                from payroll_payslips s join payroll_runs r on r.id=s.run_id join payroll_periods p on p.id=s.period_id
                join payroll_source_snapshots x on x.id=s.snapshot_id left join payroll_calculation_receipts c on c.run_id=r.id
                where p.id=? and s.employee_id=? and (?::int is null or r.version_no=?) and (?::int is null or r.version_no<?)
                    and (not ? or (r.status='APPROVED' and r.workflow_version=1 and c.run_id is not null
                        and exists(select from payroll_payslip_document_events e
                                   where e.payslip_id=s.id and e.operation='PUBLISH')))
                order by r.version_no desc limit ?
                """,(rs,n)->version(rs),period,employee,version,version,before,before,publishedOnly,limit);
    }
    private Version version(ResultSet rs) throws SQLException {
        return new Version(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getLong(4),rs.getLong(5),rs.getInt(6),rs.getInt(7),
                rs.getString(8),rs.getBoolean(9),rs.getBoolean(10),rs.getObject(11,LocalDate.class),rs.getObject(12,LocalDate.class),
                rs.getObject(13,LocalDate.class),rs.getBigDecimal(14),rs.getBigDecimal(15),rs.getBigDecimal(16));
    }
    public List<Long> employees(long period) {
        return jdbc.queryForList("select distinct employee_id from payroll_payslips where period_id=? order by employee_id",Long.class,period);
    }

    public List<ManagedVersion> management(long period,Collection<Long> employees,Long before,int limit) {
        if (employees.isEmpty()) return List.of();
        return jdbc.query("""
                select s.id,p.id,p.code,s.employee_id,r.id,r.version_no,x.version_no,r.status,p.selected_run_id=r.id,
                    (r.workflow_version=1 and c.run_id is not null),p.start_date,p.end_date,s.original_due_date,
                    s.gross_amount,s.deduction_amount,s.net_amount,e.revision_no,e.operation,e.template_version,e.recorded_at,e.actor_id,
                    o.outstanding_amount,o.settlement_status
                from payroll_payslips s join payroll_runs r on r.id=s.run_id join payroll_periods p on p.id=s.period_id
                join payroll_source_snapshots x on x.id=s.snapshot_id left join payroll_calculation_receipts c on c.run_id=r.id
                left join lateral (select revision_no,operation,template_version,recorded_at,actor_id
                    from payroll_payslip_document_events where payslip_id=s.id order by revision_no desc limit 1) e on true
                left join payroll_outstanding_salaries o on o.payslip_id=s.id and r.status='APPROVED'
                where p.id=? and s.employee_id=any(?) and (?::bigint is null or s.id<?)
                order by s.id desc limit ?
                """, ps -> {
            ps.setLong(1,period);
            ps.setArray(2,ps.getConnection().createArrayOf("bigint",employees.toArray(Long[]::new)));
            ps.setObject(3,before);
            ps.setObject(4,before);
            ps.setInt(5,limit);
        }, (rs,n) -> {
            var v=version(rs);
            var doc=rs.getObject(17,Integer.class)==null?null:new Document(v.payslipId(),rs.getInt(17),
                    rs.getString(18),rs.getString(19),rs.getTimestamp(20).toInstant(),rs.getLong(21));
            var settlement=rs.getString(23)==null?null:new Settlement(rs.getBigDecimal(22),rs.getString(23));
            return new ManagedVersion(v,doc,settlement);
        });
    }
    public Version version(long period,long employee,int version) {
        return versions(period,employee,version,null,1).stream().findFirst()
                .orElseThrow(()->new ResourceNotFoundException("Không tìm thấy phiên bản phiếu lương."));
    }
    public Version owned(long payslip,long employee) {
        var row=jdbc.query("""
                select s.period_id,r.version_no from payroll_payslips s join payroll_runs r on r.id=s.run_id
                where s.id=? and s.employee_id=?
                """,(rs,n)->new long[]{rs.getLong(1),rs.getInt(2)},payslip,employee).stream().findFirst()
                .orElseThrow(()->new ResourceNotFoundException("Không tìm thấy phiếu lương đã phát hành."));
        return version(row[0],employee,Math.toIntExact(row[1]));
    }
    public List<Long> published(long employee,Long before,int limit) {
        return jdbc.queryForList("""
                select s.id from payroll_payslips s join payroll_periods p on p.id=s.period_id and p.selected_run_id=s.run_id
                join payroll_runs r on r.id=s.run_id and r.status='APPROVED' and r.workflow_version=1
                join payroll_calculation_receipts c on c.run_id=r.id
                join lateral(select operation from payroll_payslip_document_events e where e.payslip_id=s.id order by revision_no desc limit 1) d on true
                where s.employee_id=? and d.operation<>'WITHDRAW' and (?::bigint is null or s.id<?) order by s.id desc limit ?
                """,Long.class,employee,before,before,limit);
    }
    public Detail detail(Version v) {
        if(!v.complete()) throw new ConflictException("Phiếu lương cũ thiếu kết quả đầy đủ cần đối soát trước khi sử dụng.");
        return detail(v,calculationSegments(v));
    }

    public Detail detail(Version v,List<SalarySegment> salarySegments) {
        if(!v.complete()) throw new ConflictException("Phiếu lương cũ thiếu kết quả đầy đủ cần đối soát trước khi sử dụng.");
        var segments = salarySegments.stream().map(row -> new Segment(row.from(), row.toExclusive(),
                row.standardMinutes(), row.payableMinutes(), row.amount())).toList();
        var credits=jdbc.query("""
                select work_date,slot,standard_minutes,payable_normal_minutes,reason_code from payroll_run_work_credits
                where run_id=? and employee_id=? order by work_date,slot
                """,(rs,n)->new Credit(rs.getObject(1,java.time.LocalDate.class),rs.getString(2),rs.getInt(3),rs.getInt(4),rs.getString(5)),v.runId(),v.employeeId());
        var lines=jdbc.query("""
                select id,component_code,direction,amount,source_reference_id,source_kind,basis_quantity,basis_rate,ot_multiplier,calculation_note
                from payroll_items where payslip_id=? order by component_code,source_reference_id,id
                """,(rs,n)->new Line(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getBigDecimal(4),rs.getLong(5),rs.getString(6),
                    rs.getBigDecimal(7),rs.getBigDecimal(8),rs.getBigDecimal(9),rs.getString(10)),v.payslipId());
        var settlement=jdbc.query("select outstanding_amount,settlement_status from payroll_outstanding_salaries where payslip_id=?",
                (rs,n)->new Settlement(rs.getBigDecimal(1),rs.getString(2)),v.payslipId()).stream().findFirst().orElse(null);
        var deductions = confirmedDeductions(v);
        if(deductions.size()!=1 || segments.isEmpty()) throw new ConflictException("Kết quả phiếu lương thiếu căn cứ đã xác nhận.");
        return new Detail(v,"VND",segments.getFirst().standardMinutes(),
                credits.stream().mapToInt(Credit::payableMinutes).sum(),segments,credits,lines,deductions.getFirst(),settlement);
    }

    public List<Deductions> confirmedDeductions(Version v) {
        return jdbc.query("""
                select d.bhxh_amount,d.bhyt_amount,d.bhtn_amount,d.pit_amount from payroll_source_references r
                join payroll_deduction_inputs d on d.period_id=r.period_id and d.employee_id=r.employee_id
                    and d.version_no=r.deduction_version_no and d.confirmed
                where r.snapshot_id=(select snapshot_id from payroll_payslips where id=?) and r.employee_id=? and r.source_kind='DEDUCTION'
                """,(rs,n)->new Deductions(rs.getBigDecimal(1),rs.getBigDecimal(2),rs.getBigDecimal(3),rs.getBigDecimal(4)),v.payslipId(),v.employeeId());
    }
    public List<SalarySegment> calculationSegments(Version v) {
        return jdbc.query("""
                select lower(s.segment_span),upper(s.segment_span),s.standard_period_minutes,
                    s.payable_segment_minutes,i.basis_rate,s.amount,s.source_reference_id
                from payroll_salary_segments s join payroll_items i on i.id=s.item_id
                where s.run_id=? and s.employee_id=? and i.payslip_id=?
                order by lower(s.segment_span),s.id
                """, (rs,n) -> new SalarySegment(rs.getObject(1, LocalDate.class), rs.getObject(2, LocalDate.class),
                rs.getInt(3), rs.getInt(4), rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getLong(7)),
                v.runId(), v.employeeId(), v.payslipId());
    }

    public WorkSummary calculationWork(Version v, Integer standardMinutes) {
        return jdbc.queryForObject("""
                select sum(payable_normal_minutes),
                    min(work_date) filter (where payable_normal_minutes>0),
                    max(work_date) filter (where payable_normal_minutes>0)
                from payroll_run_work_credits where run_id=? and employee_id=?
                """, (rs,n) -> new WorkSummary(standardMinutes, rs.getObject(1, Long.class),
                rs.getObject(2, LocalDate.class), rs.getObject(3, LocalDate.class)), v.runId(), v.employeeId());
    }
    public Source source(long payslip,long reference) {
        return jdbc.query("""
                select r.id,r.source_kind,r.work_date,r.assignment_id,r.contract_id,r.compensation_id,r.attendance_version_id,
                    r.leave_request_id,r.ot_detail_id,r.bonus_proposal_id,r.bonus_version_no,r.manual_input_id,r.deduction_version_no
                from payroll_source_references r join payroll_items i on i.source_reference_id=r.id
                where i.payslip_id=? and r.id=? limit 1
                """,(rs,n)->new Source(rs.getLong(1),rs.getString(2),rs.getObject(3,java.time.LocalDate.class),rs.getObject(4,Long.class),
                    rs.getObject(5,Long.class),rs.getObject(6,Long.class),rs.getObject(7,Long.class),rs.getObject(8,Long.class),
                    rs.getObject(9,Long.class),rs.getObject(10,Long.class),rs.getObject(11,Integer.class),rs.getObject(12,Long.class),
                    rs.getObject(13,Integer.class)),payslip,reference).stream().findFirst()
                    .orElseThrow(()->new ResourceNotFoundException("Không tìm thấy nguồn của phiếu lương."));
    }
}
