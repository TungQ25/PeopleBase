package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.service.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.*;

@Repository
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
public class PayrollCalculationResultStore {
    private final JdbcTemplate jdbc;
    private final PayrollRunCreditStore credits;
    private final PayrollCalculationItemStore items;

    public record Header(long periodId,Long snapshotId,Integer snapshotVersion,String status) {}
    public record Run(long id,long periodId,long snapshotId,long actorId,String engine,String status) {}

    public Header header(long period,boolean lock) {
        return jdbc.query("""
                select p.id,p.input_snapshot_id,s.version_no,p.status from payroll_periods p
                left join payroll_source_snapshots s on s.id=p.input_snapshot_id where p.id=?
                """+(lock ? " for update of p" : ""),(rs,n)->new Header(rs.getLong(1),rs.getObject(2,Long.class),
                rs.getObject(3,Integer.class),rs.getString(4)),period).stream().findFirst()
                .orElseThrow(()->new ResourceNotFoundException("Không tìm thấy kỳ lương."));
    }

    public Run run(long id,boolean lock) {
        return jdbc.query("select id,period_id,snapshot_id,calculated_by_id,calculation_version,status from payroll_runs where id=?"+(lock ? " for update" : ""),
                (rs,n)->new Run(rs.getLong(1),rs.getLong(2),rs.getLong(3),rs.getLong(4),rs.getString(5),rs.getString(6)),id)
                .stream().findFirst().orElseThrow(()->new ResourceNotFoundException("Không tìm thấy Run."));
    }

    public boolean completed(long run) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select from payroll_calculation_receipts where run_id=?)",Boolean.class,run));
    }

    public void verifyFresh(long snapshot,Long run,boolean lock) {
        if(lock) {
            jdbc.queryForList("""
                    select p.id from attendance_periods p where exists(select from payroll_snapshot_attendance_days d
                        join attendance_period_versions v on v.id=d.period_version_id where d.snapshot_id=? and v.period_id=p.id)
                    order by p.id for share
                    """,Long.class,snapshot);
            jdbc.queryForList("select d.id from overtime_request_details d join payroll_source_references r on r.ot_detail_id=d.id where r.snapshot_id=? order by d.id for share of d",
                    Long.class,snapshot);
            jdbc.queryForList("select a.id from kpi_bonus_awards a join payroll_source_references r on r.bonus_award_id=a.id where r.snapshot_id=? order by a.id for share of a",
                    Long.class,snapshot);
        }
        boolean invalid=Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from payroll_snapshot_attendance_days d join attendance_period_versions v on v.id=d.period_version_id
                        join attendance_periods p on p.id=v.period_id
                        where d.snapshot_id=? and (p.state<>'FINALIZED' or p.current_finalized_version_no<>v.version_no))
                    or exists(select from payroll_source_references r where r.snapshot_id=? and (
                        r.source_kind not in ('EMPLOYMENT','CONTRACT','COMPENSATION','LEAVE','DEDUCTION','MANUAL','PAID_OT','KPI_BONUS')
                        or r.source_kind='PAID_OT' and not exists(select from overtime_payroll_sources s where s.detail_id=r.ot_detail_id
                            and s.confirmation_id=r.ot_confirmation_id and s.posting_id=r.ot_posting_id
                            and s.confirmed_seconds=r.ot_confirmed_seconds and s.paid_multiplier=r.ot_multiplier)
                        or r.source_kind='KPI_BONUS' and not exists(select from kpi_approved_bonus_sources s
                            join payroll_periods p on p.id=r.period_id
                            where s.proposal_id=r.bonus_proposal_id and s.proposal_version_no=r.bonus_version_no
                                and s.employee_id=r.employee_id and s.payout_period_code=p.code
                                and s.approved_amount=r.bonus_approved_amount and s.approved_at<p.first_input_locked_at)
                        or r.source_kind='LEAVE' and not exists(select from workflow_requests w where w.id=r.leave_request_id and w.status='APPROVED')
                        or r.source_kind='DEDUCTION' and exists(select from payroll_deduction_inputs n
                            where n.period_id=r.period_id and n.employee_id=r.employee_id and n.version_no>r.deduction_version_no)))
                    or exists(select from payroll_calculation_blockers i join payroll_source_snapshots s on s.period_id=i.period_id
                        where s.id=? and i.blocking and i.resolved_at is null and i.run_id is distinct from ?::bigint)
                    or exists(select from payroll_adjustments a join payroll_source_snapshots s on s.period_id=a.target_period_id
                        where s.id=? and a.status<>'REJECTED')
                    or exists(select from payroll_source_references r join payroll_earning_claims c
                        on c.bonus_award_id=r.bonus_award_id or c.ot_detail_id=r.ot_detail_id
                        where r.snapshot_id=? and c.run_id is distinct from ?::bigint)
                    or exists(select from payroll_manual_inputs m join payroll_source_snapshots s on s.period_id=m.period_id
                        where s.id=? and not exists(select from payroll_source_references r
                            where r.snapshot_id=s.id and r.manual_input_id=m.id))
                    or exists(select from kpi_approved_bonus_sources b join payroll_periods p on p.code=b.payout_period_code
                        join payroll_source_snapshots s on s.period_id=p.id where s.id=?
                            and not exists(select from payroll_source_references r where r.snapshot_id=s.id and r.bonus_proposal_id=b.proposal_id))
                    or exists(select from overtime_payroll_sources o join payroll_periods p on p.period_span @> o.work_date
                        join payroll_source_snapshots s on s.period_id=p.id where s.id=?
                            and (not exists(select from payroll_plan_assignments a where a.employee_id=o.employee_id and a.effective_period @> o.work_date)
                                or exists(select from payroll_plan_assignments a where a.employee_id=o.employee_id
                                    and a.effective_period @> o.work_date and a.plan_code=p.plan_code))
                            and not exists(select from payroll_source_references r where r.snapshot_id=s.id and r.ot_detail_id=o.detail_id))
                """,Boolean.class,snapshot,snapshot,snapshot,run,snapshot,snapshot,run,snapshot,snapshot,snapshot));
        if(invalid) throw new ConflictException("Nguồn đã khóa thay đổi, đã được ghi nhận hoặc còn vấn đề/điều chỉnh chưa đối soát.");
    }

    public void persist(Run run,PayrollCalculationStore.Captured source,List<PayrollOfficialWorkCreditService.Employee> work,
                        PayrollNetCalculator.Result result) {
        long id=run.id();
        if(Boolean.TRUE.equals(jdbc.queryForObject("select exists(select from payroll_payslips where run_id=?)",Boolean.class,id)))
            throw new ConflictException("Run có kết quả dở dang; không ghi đè hoặc tiếp tục bằng nguồn hiện tại.");
        jdbc.update("update payroll_runs set gross_amount=?,deduction_amount=?,net_amount=? where id=?",
                result.gross(),result.deductions(),result.net(),id);
        for(var employee:result.employees()) {
            jdbc.update("""
                    insert into payroll_payslips(run_id,period_id,snapshot_id,employee_id,gross_amount,deduction_amount,net_amount,original_due_date)
                    select r.id,r.period_id,r.snapshot_id,?,?,?,?,p.payout_target_date from payroll_runs r
                    join payroll_periods p on p.id=r.period_id where r.id=?
                    """,employee.employeeId(),employee.gross(),employee.deductions(),employee.net(),id);
        }
        credits.append(id,work);
        var lines=result.employees().stream().flatMap(e->e.items().stream()).toList();
        items.append(id,lines);
        jdbc.update("""
                insert into payroll_calculation_receipts(run_id,period_id,snapshot_id,engine_version,fingerprint,employee_count,credit_count,item_count)
                values (?,?,?,?,?,?,?,?)
                """,id,run.periodId(),run.snapshotId(),run.engine(),source.fingerprint(),result.employees().size(),
                work.stream().mapToInt(e->e.credits().size()).sum(),lines.size());
    }
}
