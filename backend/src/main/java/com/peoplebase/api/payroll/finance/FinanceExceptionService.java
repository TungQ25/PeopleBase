package com.peoplebase.api.payroll.finance;

import com.peoplebase.api.common.exception.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.peoplebase.api.payroll.finance.PayrollFinanceOperationalGateway.Operation;
import static com.peoplebase.api.payroll.finance.PayrollFinanceEvidenceGateway.Purpose;

@Service
@RequiredArgsConstructor
@Transactional
class FinanceExceptionService {
    private final FinanceCommand command;
    private final FinanceStore store;
    private final FinanceExceptionStore exceptions;
    private final FinanceAccess access;
    public Map<String,Object> propose(long id,FinanceRequests.CloseException request,Authentication actor){
        return command.execute(id,FinanceAccess.EXCEPTION,"EXCEPTION","payslips/"+id+"/close-exceptions",request,request.version(),request.idempotencyKey(),request.reason(),actor,flow->{
            flow.prove(Operation.CLOSE_EXCEPTION);
            var balance=store.money(store.outstanding(id),"outstanding_amount");
            FinanceRules.supplementary(store.day(flow.slip,"original_due_date"),request.supplementaryExpectedDate(),balance);
            // Validate the reference without returning another employee's account details.
            var responsible=store.actor(request.responsibleAccountId());
            if(responsible==null||responsible.employeeId()==null||!"MEMBER".equals(responsible.accountType())||!"ACTIVE".equals(responsible.status()))
                throw new BusinessRuleException("Người phụ trách cần tài khoản thành viên đang hoạt động.");
            flow.evidence(Purpose.CLOSE_EXCEPTION,null,null,"PROPOSED",balance,null,store.json().writeValueAsString(Map.of(
                "responsibleAccountId",Long.toString(request.responsibleAccountId()),"supplementaryDate",request.supplementaryExpectedDate().toString(),
                "originalDueDate",flow.slip.get("original_due_date"))),request.evidenceAssetId(),null,null);
            var rows=store.exceptions(id);int revision=rows.isEmpty()?0:Math.toIntExact(store.number(rows.getLast(),"version_no"));
            long proposal=exceptions.propose(id,revision,request.supplementaryExpectedDate(),request.responsibleAccountId(),request.evidenceAssetId(),request.reason(),flow.account(),command.now());
            return FinanceCommand.Result.one(proposal,"PROPOSED");
        });
    }
    public Map<String,Object> decide(long proposalId,FinanceRequests.Decision request,Authentication actor){
        if(!Set.of("APPROVE","REJECT").contains(request.action()))throw new BusinessRuleException("Ngoại lệ chỉ nhận Approve hoặc Reject.");
        command.operator(actor,FinanceAccess.EXCEPTION_APPROVE);
        var proposal=store.exception(proposalId,false);long id=store.number(proposal,"payslip_id");
        return command.execute(id,FinanceAccess.EXCEPTION_APPROVE,"EXCEPTION_"+request.action(),"close-exceptions/"+proposalId+"/decision",request,
            request.version(),request.idempotencyKey(),request.reason(),actor,flow->{
                var rows=store.exceptions(id);
                if(proposal.get("approved_at")!=null||rows.isEmpty()||store.number(rows.getLast(),"id")!=proposalId||store.exceptionDecided(proposalId,id))
                    throw new ConflictException("Đề xuất ngoại lệ không còn hiện hành hoặc đã có quyết định.");
                FinanceSoD.distinctAccount(flow.account(),store.number(proposal,"made_by_id"));
                if("REJECT".equals(request.action()))
                    return new FinanceCommand.Result(List.of(Long.toString(proposalId)),List.of(Long.toString(proposalId)),"REJECTED");
                flow.prove(Operation.CLOSE_EXCEPTION_APPROVAL);
                flow.evidence(Purpose.CLOSE_EXCEPTION,null,null,"APPROVAL",store.money(proposal,"outstanding_amount"),null,store.json().writeValueAsString(Map.of(
                    "responsibleAccountId",proposal.get("responsible_by_id"),"supplementaryDate",proposal.get("supplementary_expected_date"),
                    "originalDueDate",proposal.get("original_due_date"))),
                    store.number(proposal,"evidence_asset_id"),null,null);
                var grant=access.slip(flow.actor,FinanceAccess.EXCEPTION_APPROVE,flow.slip,flow.time.date(),true).stream()
                    .filter(g->g.permission().equals(FinanceAccess.EXCEPTION_APPROVE)).findFirst().orElseThrow().proof();
                if(!"ROLE".equals(grant.source())||grant.grantId()==null||grant.roleId()==null)throw com.peoplebase.api.auth.service.AuthorizationService.denied();
                long permission=store.jdbc().queryForObject("select id from permissions where code=? and active",Long.class,FinanceAccess.EXCEPTION_APPROVE);
                long approved=exceptions.approve(proposalId,Math.toIntExact(store.number(proposal,"version_no")),
                    new FinanceExceptionStore.ApprovalTuple(flow.account(),grant.grantId(),grant.roleId(),permission,command.now()));
                return new FinanceCommand.Result(List.of(Long.toString(approved)),List.of(Long.toString(proposalId)),"APPROVED");
            });
    }
}
