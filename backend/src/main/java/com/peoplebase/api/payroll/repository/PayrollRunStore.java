package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.dto.PayrollRunDtos.*;
import java.time.Instant;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.*;

@Repository
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
public class PayrollRunStore {
    private final JdbcTemplate jdbc;
    public void reserve() {
        try { jdbc.queryForObject("select id from user_accounts where account_type='SYSTEM_OWNER' for update nowait",Long.class); }
        catch(org.springframework.dao.ConcurrencyFailureException ex) { throw new ConflictException("Kỳ đang có lệnh khác; kiểm tra phiên bản và thử lại."); }
        catch(org.springframework.jdbc.UncategorizedSQLException ex) {
            if("55P03".equals(ex.getSQLException().getSQLState())) throw new ConflictException("Kỳ đang có lệnh khác; kiểm tra phiên bản và thử lại.");
            throw ex;
        }
    }
    public Period period(long id,boolean lock) {
        return jdbc.query("""
                select p.id,p.status,p.workflow_revision,p.current_run_id,p.selected_run_id,p.input_snapshot_id,s.version_no,
                    (select max(version_no) from payroll_runs where period_id=p.id)
                from payroll_periods p left join payroll_source_snapshots s on s.id=p.input_snapshot_id where p.id=?
                """+(lock ? " for update of p" : ""),(rs,n)->new Period(rs.getLong(1),rs.getString(2),rs.getLong(3),
                rs.getObject(4,Long.class),rs.getObject(5,Long.class),rs.getObject(6,Long.class),rs.getObject(7,Integer.class),
                rs.getObject(8,Integer.class)),id).stream().findFirst().orElseThrow(()->new ResourceNotFoundException("Không tìm thấy kỳ lương."));
    }
    public List<Long> participants(long period) {
        return jdbc.queryForList("""
                select employee_id from payroll_payslips where period_id=?
                union select employee_id from payroll_source_references where period_id=?
                union select employee_id from payroll_snapshot_attendance_days where period_id=?
                union select employee_id from payroll_issues where period_id=? and employee_id is not null order by employee_id
                """,Long.class,period,period,period,period);
    }
    public List<Run> runs(long period,Integer version,Integer before,int limit) {
        return jdbc.query("""
                select r.id,r.version_no,r.snapshot_id,s.version_no,r.status,r.workflow_version,r.calculation_version,
                    r.calculated_by_id,r.calculated_at,r.reviewed_by_id,r.reviewed_at,r.gross_amount,r.deduction_amount,r.net_amount,
                    p.current_run_id=r.id,p.selected_run_id=r.id,c.run_id is not null,r.approved_by_id,r.approved_at
                from payroll_runs r join payroll_periods p on p.id=r.period_id join payroll_source_snapshots s on s.id=r.snapshot_id
                left join payroll_calculation_receipts c on c.run_id=r.id
                where r.period_id=? and (?::int is null or r.version_no=?) and (?::int is null or r.version_no<?)
                order by r.version_no desc limit ?
                """,(rs,n)->new Run(rs.getLong(1),rs.getInt(2),rs.getLong(3),rs.getInt(4),rs.getString(5),rs.getInt(6),rs.getString(7),
                rs.getLong(8),rs.getTimestamp(9).toInstant(),rs.getObject(10,Long.class),
                rs.getTimestamp(11)==null ? null : rs.getTimestamp(11).toInstant(),rs.getObject(18,Long.class),
                rs.getTimestamp(19)==null ? null : rs.getTimestamp(19).toInstant(),rs.getBigDecimal(12),rs.getBigDecimal(13),
                rs.getBigDecimal(14),rs.getBoolean(15),rs.getBoolean(16),rs.getBoolean(17)),period,version,version,before,before,limit);
    }
    public Run run(long period,int version) {
        return runs(period,version,null,1).stream().findFirst().orElseThrow(()->new ResourceNotFoundException("Không tìm thấy phiên bản Run."));
    }
    public List<Employee> employees(long run) {
        return jdbc.query("select employee_id,gross_amount,deduction_amount,net_amount from payroll_payslips where run_id=? order by employee_id",
                (rs,n)->new Employee(rs.getLong(1),rs.getBigDecimal(2),rs.getBigDecimal(3),rs.getBigDecimal(4)),run);
    }
    public List<Event> events(long run) {
        return jdbc.query("select id,action,actor_id,occurred_at,reason from payroll_run_events where run_id=? order by id",
                (rs,n)->new Event(rs.getLong(1),rs.getString(2),rs.getLong(3),rs.getTimestamp(4).toInstant(),rs.getString(5)),run);
    }
    public Run create(Period period,long actor) {
        if(period.latestRunVersion()!=null && period.latestRunVersion()==Integer.MAX_VALUE) throw new ConflictException("Không thể tăng phiên bản Run.");
        if (hasRunForSnapshot(period.periodId(), period.snapshotId()))
            throw new ConflictException("Snapshot đã có Run; cần mở lại và tạo snapshot thay thế.");
        int version=period.latestRunVersion()==null ? 1 : period.latestRunVersion()+1;
        jdbc.update("""
                insert into payroll_runs(period_id,snapshot_id,version_no,calculated_by_id,calculated_at,calculation_version,
                    gross_amount,deduction_amount,net_amount,workflow_version)
                values (?,?,?,?,clock_timestamp(),'M01/1',0,0,0,1)
                """,period.periodId(),period.snapshotId(),version,actor);
        return run(period.periodId(),version);
    }

    public boolean hasRunForSnapshot(long periodId, Long snapshotId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select from payroll_runs where period_id=? and snapshot_id=?)",
                Boolean.class, periodId, snapshotId));
    }
    public Period transition(Period previous,String status,Long current,Long selected) {
        if(jdbc.update("""
                update payroll_periods set status=?,current_run_id=?,selected_run_id=?,workflow_revision=workflow_revision+1
                where id=? and workflow_revision=? and status=?
                """,status,current,selected,previous.periodId(),previous.revision(),previous.status())!=1)
            throw new ConflictException("Phiên bản hoặc trạng thái kỳ lương đã đổi.");
        return period(previous.periodId(),false);
    }
    public void event(long period,Long run,String action,long actor,String reason) {
        jdbc.update("insert into payroll_run_events(period_id,run_id,action,actor_id,reason) values (?,?,?,?,?)",period,run,action,actor,reason);
    }
    public void supersede(Run run) {
        if(jdbc.update("update payroll_runs set status='SUPERSEDED' where id=? and workflow_version=1 and status in ('CALCULATED','IN_REVIEW')",run.id())!=1)
            throw new ConflictException("Không thể thay thế Run đã duyệt hoặc không hiện hành.");
    }
    public void review(Run run,long actor) {
        if(jdbc.update("update payroll_runs set status='IN_REVIEW',reviewed_by_id=?,reviewed_at=clock_timestamp() where id=? and workflow_version=1 and status='CALCULATED'",
                actor,run.id())!=1) throw new ConflictException("Run không còn ở trạng thái cho phép review.");
    }
    public boolean independent(long run,long actor) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select payroll_approver_independent(?,?)",Boolean.class,run,actor));
    }
    public String snapshotFingerprint(long snapshot) {
        return jdbc.queryForObject("select encode(fingerprint,'hex') from payroll_snapshot_manifests where snapshot_id=?",
                String.class,snapshot);
    }
    public record Candidate(long id,String username) {}
    public List<Candidate> approvers() {
        return jdbc.query("""
                select a.id,a.username from user_accounts a where a.status='ACTIVE' and
                    (a.account_type='SYSTEM_OWNER' or exists(select from account_roles g join roles r on r.id=g.role_id
                        join role_permissions rp on rp.role_id=r.id join permissions p on p.id=rp.permission_id
                        where g.account_id=a.id and r.active and p.active and p.code='payroll.approve'
                            and g.valid_from<=clock_timestamp() and (g.valid_to is null or g.valid_to>clock_timestamp()))) order by a.id
                """,(rs,n)->new Candidate(rs.getLong(1),rs.getString(2)));
    }
    public void approve(Run run,com.peoplebase.api.payroll.service.PayrollRunFoundation.Authority authority,long evidence) {
        jdbc.update("""
                insert into payroll_earning_claims(item_id,run_id,period_id,employee_id,snapshot_id,source_reference_id,bonus_award_id,ot_detail_id)
                select i.id,i.run_id,i.period_id,i.employee_id,i.snapshot_id,i.source_reference_id,s.bonus_award_id,s.ot_detail_id
                from payroll_items i join payroll_source_references s on s.id=i.source_reference_id
                where i.run_id=? and i.source_kind in ('PAID_OT','KPI_BONUS')
                """,run.id());
        var proof=authority.grant();
        if(jdbc.update("""
                update payroll_runs set status='APPROVED',approved_by_id=?,approved_at=clock_timestamp(),
                    approval_authority_source=?,approval_role_grant_id=?,approval_role_id=?,approval_scope=?,
                    approval_permission_id=(select id from permissions where code='payroll.approve' and active),approval_evidence_asset_id=?
                where id=? and workflow_version=1 and status='IN_REVIEW'
                """,authority.actorId(),proof.source(),proof.grantId(),proof.roleId(),proof.scope(),evidence,run.id())!=1)
            throw new ConflictException("Run không còn ở trạng thái cho phép duyệt.");
    }
    public List<Item> items(long run) {
        return items(run, null);
    }
    public List<Item> items(long run, Long employee) {
        return jdbc.query("""
                select employee_id,component_code,direction,amount,source_reference_id,source_kind,basis_quantity,basis_rate,ot_multiplier,calculation_note
                from payroll_items where run_id=? and (?::bigint is null or employee_id=?)
                order by employee_id,component_code,source_reference_id,id
                """,(rs,n)->new Item(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getBigDecimal(4),rs.getLong(5),rs.getString(6),
                rs.getBigDecimal(7),rs.getBigDecimal(8),rs.getBigDecimal(9),rs.getString(10)),run,employee,employee);
    }
    public List<Difference> differences(long period,Run run) {
        return jdbc.query("""
                with previous as (select id from payroll_runs where period_id=? and version_no<? order by version_no desc limit 1),
                old as (select x.* from payroll_payslips x join previous p on p.id=x.run_id),
                latest as (select * from payroll_payslips where run_id=?)
                select p.id,coalesce(n.employee_id,o.employee_id),o.net_amount,n.net_amount,
                    coalesce(n.gross_amount,0)-coalesce(o.gross_amount,0),
                    coalesce(n.deduction_amount,0)-coalesce(o.deduction_amount,0),coalesce(n.net_amount,0)-coalesce(o.net_amount,0)
                from (latest n full join old o on o.employee_id=n.employee_id) cross join previous p
                order by coalesce(n.employee_id,o.employee_id)
                """,(rs,n)->new Difference(rs.getLong(1),rs.getLong(2),rs.getBigDecimal(3),rs.getBigDecimal(4),rs.getBigDecimal(5),
                rs.getBigDecimal(6),rs.getBigDecimal(7)),period,run.version(),run.id());
    }
}
