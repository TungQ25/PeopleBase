package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.common.exception.ConflictException;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.*;

/** Native Close Exception version persistence only. Authorization, historical approval scope,
 * source/evidence/operational proof, decision lifecycle and V6 audit are command-service duties.
 * Native rows are fully immutable; approval appends a version preserving the exact proposal.
 * No permission mapping, default grants, exception waiver, rejection or Period Close is implemented here.
 */
@Repository
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
class FinanceExceptionStore {
    private final FinanceStore store;
    private final FinanceSettlementStore settlement;

    private int revision(long payslipId,int expected) {
        int current=store.jdbc().queryForObject("select coalesce(max(version_no),0) from payroll_close_exceptions where payslip_id=?",Integer.class,payslipId);
        if(current!=expected||current==Integer.MAX_VALUE)
            throw new ConflictException("Phiên bản ngoại lệ đã thay đổi.");
        return current+1;
    }
    long propose(long payslipId,int expectedRevision,LocalDate supplementary,long responsible,long evidenceAsset,
            String reason,long maker,Instant madeAt) {
        var slip=settlement.lock(payslipId,maker);
        var balance=store.money(store.outstanding(payslipId),"outstanding_amount");
        var original=store.day(slip,"original_due_date");
        FinanceRules.supplementary(original,supplementary,balance);
        int next=revision(payslipId,expectedRevision);
        return store.jdbc().queryForObject("""
            insert into payroll_close_exceptions(payslip_id,run_id,period_id,employee_id,version_no,original_due_date,
                supplementary_expected_date,outstanding_amount,responsible_by_id,reason,evidence_asset_id,made_by_id,made_at)
            values(?,?,?,?,?,?,?,?,?,?,?,?,?) returning id
            """,Long.class,payslipId,store.number(slip,"run_id"),store.number(slip,"period_id"),store.number(slip,"employee_id"),
            next,original,supplementary,balance,responsible,reason,evidenceAsset,maker,Timestamp.from(madeAt));
    }
    record ApprovalTuple(long accountId,long roleGrantId,long roleId,long permissionId,Instant approvedAt) {}
    long approve(long proposalId,int expectedRevision,ApprovalTuple approval) {
        var proposal=store.exception(proposalId,false);
        long payslipId=store.number(proposal,"payslip_id");
        var slip=settlement.lock(payslipId,approval.accountId());
        int next=revision(payslipId,expectedRevision);
        if(proposal.get("approved_at")!=null||store.number(proposal,"version_no")!=expectedRevision)
            throw new ConflictException("Chỉ nối approval cho đúng đề xuất hiện hành chưa có quyết định.");
        FinanceSoD.distinctAccount(approval.accountId(),store.number(proposal,"made_by_id"));
        var balance=store.money(store.outstanding(payslipId),"outstanding_amount");
        if(balance.signum()<=0||balance.compareTo(store.money(proposal,"outstanding_amount"))!=0
                ||!Objects.equals(slip.get("original_due_date"),proposal.get("original_due_date")))
            throw new ConflictException("Nghĩa vụ đã thay đổi; cần đề xuất ngoại lệ theo nguồn hiện hành.");
        return store.jdbc().queryForObject("""
            insert into payroll_close_exceptions(payslip_id,run_id,period_id,employee_id,version_no,original_due_date,
                supplementary_expected_date,outstanding_amount,responsible_by_id,reason,evidence_asset_id,made_by_id,made_at,
                approved_by_id,approved_at,approval_role_grant_id,approval_role_id,approval_permission_id)
            select payslip_id,run_id,period_id,employee_id,?,original_due_date,supplementary_expected_date,outstanding_amount,
                responsible_by_id,reason,evidence_asset_id,made_by_id,made_at,?,?,?,?,? from payroll_close_exceptions where id=? returning id
            """,Long.class,next,approval.accountId(),Timestamp.from(approval.approvedAt()),approval.roleGrantId(),approval.roleId(),approval.permissionId(),proposalId);
    }
}
