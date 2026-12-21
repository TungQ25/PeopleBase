package com.peoplebase.api.payroll.service;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.dto.PayrollCorrectionDtos.*;
import com.peoplebase.api.payroll.repository.PayrollRunStore;
import com.peoplebase.api.payroll.service.PayrollRunFoundation.Action;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.validation.annotation.Validated;
import tools.jackson.databind.ObjectMapper;

@Service
@Validated
@RequiredArgsConstructor
public class PayrollFinanceHandoverService {
    private final PayrollRunStore runs;
    private final PayrollRunFoundation access;
    private final PayrollFoundation audit;
    private final PayrollApprovedReconciliationService reconciliations;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private record Basis(Reconciliation result,long snapshotId) {}

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public HandoverCandidate candidate(@Positive long period,@Positive long reconciliation,String username) {
        access.begin(username,Action.HANDOVER,false);
        var basis=basis(period,reconciliation,false);
        var c=basis.result();
        authorizeBasis(period,c,username,false);
        Long packet=jdbc.query("select id from payroll_finance_handovers where reconciliation_id=?",
                (r,n)->r.getLong(1),c.id()).stream().findFirst().orElse(null);
        if(packet==null) requireReady(c,false);
        return new HandoverCandidate(c.id(),c.revision(),period,c.originRunId(),basis.snapshotId(),c.employeeId(),
                c.targetPeriodId(),c.sourceFingerprint(),c.signedNetDelta(),c.blockers(),packet);
    }

    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public Delivery read(@Positive long period,@Positive long packet,String username) {
        long actor=access.begin(username,Action.VIEW,false);
        var result=packet(period,packet);authorize(result,username,Action.VIEW);
        var delivery=new Delivery(result,finance(result));
        audit.recordAudit(actor,"PAYROLL_FINANCE_HANDOVER_VIEW","PayrollPeriod",period,"View authorized Finance handover",Map.of(),
                Map.of("handoverId",Long.toString(packet),"employeeId",Long.toString(result.employeeId()),"sourceFingerprint",result.sourceFingerprint()));
        authorize(result,username,Action.VIEW);
        return delivery;
    }

    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Delivery prepare(@Positive long period,@NotNull @Valid Handover input,String username) {
        runs.reserve();long actor=access.begin(username,Action.HANDOVER,true);
        var existing=jdbc.query("select id,period_id=? and actor_id=? and payload=cast(? as jsonb) matches from payroll_finance_handovers where request_key=?",
                (r,n)->{if(!r.getBoolean(2))throw new ConflictException("Mã lệnh đã được sử dụng.");return r.getLong(1);},period,actor,json.writeValueAsString(input),input.requestKey());
        if(!existing.isEmpty()) {var p=packet(period,existing.getFirst());authorize(p,username,Action.HANDOVER);return new Delivery(p,finance(p));}
        var basis=basis(period,input.reconciliationId(),true);
        var c=basis.result();
        authorizeBasis(period,c,username,true);
        if(Boolean.TRUE.equals(jdbc.queryForObject("select exists(select from payroll_finance_handovers where reconciliation_id=?)",Boolean.class,c.id())))
            throw new ConflictException("Đối soát đã có gói bàn giao.");
        requireReady(c,true);
        var lines=new ArrayList<HandoverLine>();BigDecimal remainingNet=BigDecimal.ZERO;
        for(var line:c.items()) {
            var recognized=jdbc.queryForObject("""
                    select coalesce(sum(a.signed_amount),0) from payroll_finance_adjustment_links l
                    join payroll_adjustments a on a.id=l.adjustment_id join payroll_items i on i.id=a.origin_item_id
                    where a.origin_run_id=? and a.employee_id=? and i.component_code=? and i.direction=? and a.status='POSTED'
                    """,BigDecimal.class,c.originRunId(),c.employeeId(),line.component(),line.direction());
            var remaining=line.signedDelta().subtract(recognized);
            lines.add(new HandoverLine(line.number(),line.component(),line.direction(),line.originalItemIds(),line.signedDelta(),recognized,remaining));
            remainingNet=remainingNet.add(line.direction().equals("EARNING")?remaining:remaining.negate());
        }
        long id=jdbc.queryForObject("select nextval(pg_get_serial_sequence('payroll_finance_handovers','id'))",Long.class);
        long slip=jdbc.queryForObject("select id from payroll_payslips where run_id=? and employee_id=?",Long.class,c.originRunId(),c.employeeId());
        var packet=new Packet(id,c.id(),c.revision(),period,c.originRunId(),basis.snapshotId(),slip,c.employeeId(),c.targetPeriodId(),"VND",c.sourceFingerprint(),
                c.originalNet(),c.correctedNet(),remainingNet,List.copyOf(lines),c.basis(),c.blockers());
        jdbc.update("insert into payroll_finance_handovers(id,request_key,period_id,reconciliation_id,actor_id,payload,packet) values (?,?,?,?,?,cast(? as jsonb),cast(? as jsonb))",
                id,input.requestKey(),period,c.id(),actor,json.writeValueAsString(input),json.writeValueAsString(packet));
        audit.recordAudit(actor,"PAYROLL_FINANCE_HANDOVER_PREPARED","PayrollPeriod",period,input.reason(),Map.of(),Map.of("handoverId",Long.toString(id),"reconciliationId",Long.toString(c.id()),"sourceFingerprint",c.sourceFingerprint()));
        authorize(packet,username,Action.HANDOVER);
        return new Delivery(packet,finance(packet));
    }

    private Basis basis(long period,long id,boolean lock) {
        return jdbc.query("select result,origin_snapshot_id from payroll_source_reconciliations where id=? and period_id=?"
                        +(lock?" for share":""),
                (r,n)->new Basis(json.readValue(r.getString(1),Reconciliation.class),r.getLong(2)),id,period)
                .stream().findFirst().orElseThrow(()->new ResourceNotFoundException("Không tìm thấy đối soát nguồn."));
    }

    private void authorizeBasis(long period,Reconciliation c,String username,boolean lock) {
        access.authorize(username,runs.period(period,lock),Action.HANDOVER);
        access.authorizeEmployee(username,period,c.employeeId(),Action.HANDOVER);
        access.authorizeEmployee(username,c.targetPeriodId(),c.employeeId(),Action.HANDOVER);
    }

    private void requireReady(Reconciliation c,boolean lock) {
        if(c.revision()!=jdbc.queryForObject("select max(revision_no) from payroll_source_reconciliations where origin_run_id=? and employee_id=?",
                Integer.class,c.originRunId(),c.employeeId())) throw new ConflictException("Đối soát đã có phiên bản thay thế.");
        reconciliations.verifyCurrent(c.id());
        if(!"OPEN".equals(runs.period(c.targetPeriodId(),lock).status())) throw new ConflictException("Kỳ nhận đã khóa.");
        if(Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select from payroll_finance_handovers h join payroll_source_reconciliations p on p.id=h.reconciliation_id
                  where p.origin_run_id=? and p.employee_id=? and (not exists(select from payroll_finance_receipts r where r.handover_id=h.id)
                    or exists(select from payroll_finance_adjustment_links l join payroll_adjustments a on a.id=l.adjustment_id
                      where l.handover_id=h.id and a.status not in ('POSTED','REJECTED'))))
                """,Boolean.class,c.originRunId(),c.employeeId()))) throw new ConflictException("Gói trước còn chờ Finance xử lý.");
    }

    @Transactional(isolation=Isolation.SERIALIZABLE)
    public Delivery receive(@Positive long period,@Positive long id,@NotNull @Valid FinanceReceipt input,String username) {
        runs.reserve();long actor=access.begin(username,Action.FINANCE,true);
        var packet=packet(period,id);authorize(packet,username,Action.FINANCE);
        var old=jdbc.query("select handover_id=? and actor_id=? and payload=cast(? as jsonb) from payroll_finance_receipts where request_key=?",
                (r,n)->r.getBoolean(1),id,actor,json.writeValueAsString(input),input.requestKey());
        if(!old.isEmpty()){if(!old.getFirst())throw new ConflictException("Mã lệnh đã được sử dụng.");return new Delivery(packet,finance(packet));}
        reconciliations.verifyCurrent(packet.reconciliationId());
        if(!packet.sourceFingerprint().equals(input.sourceFingerprint()) || new HashSet<>(input.adjustmentIds()).size()!=input.adjustmentIds().size())
            throw new ConflictException("Sai phiên bản hoặc Adjustment bị trùng.");
        var adjustments=new ArrayList<Adjustment>();
        for(long adjustment:input.adjustmentIds()) adjustments.add(jdbc.query("""
                select a.id,a.status,a.signed_amount,a.origin_item_id,a.posted_run_id,a.posted_item_id from payroll_adjustments a
                join payroll_items i on i.id=a.origin_item_id and i.source_reference_id=a.old_source_id
                where a.id=? and a.origin_run_id=? and a.employee_id=? and a.target_period_id=? and a.status<>'REJECTED' for share of a
                """,(r,n)->new Adjustment(r.getLong(1),r.getString(2),r.getBigDecimal(3),r.getLong(4),r.getObject(5,Long.class),r.getObject(6,Long.class)),
                adjustment,packet.originRunId(),packet.employeeId(),packet.targetPeriodId()).stream().findFirst()
                .orElseThrow(()->new ConflictException("Adjustment chưa tồn tại hoặc không khớp nguồn bàn giao.")));
        for(var line:packet.items()) {
            var amount=adjustments.stream().filter(a->line.originalItemIds().contains(a.originItemId())).map(Adjustment::signedAmount).reduce(BigDecimal.ZERO,BigDecimal::add);
            if(amount.compareTo(line.remainingDelta())!=0)throw new ConflictException("Tổng Adjustment không khớp chênh lệch bàn giao.");
        }
        if(adjustments.stream().anyMatch(a->packet.items().stream().noneMatch(l->l.originalItemIds().contains(a.originItemId()))))
            throw new ConflictException("Adjustment không thuộc các item nguồn.");
        jdbc.update("insert into payroll_finance_receipts(request_key,handover_id,actor_id,payload) values (?,?,?,cast(? as jsonb))",input.requestKey(),id,actor,json.writeValueAsString(input));
        for(var a:adjustments) jdbc.update("insert into payroll_finance_adjustment_links(handover_id,adjustment_id) values (?,?)",id,a.id());
        audit.recordAudit(actor,"PAYROLL_FINANCE_HANDOVER_RECEIVED","PayrollPeriod",period,input.reason(),Map.of(),Map.of("handoverId",Long.toString(id),"adjustmentCount",Integer.toString(adjustments.size())));
        authorize(packet,username,Action.FINANCE);
        return new Delivery(packet,finance(packet));
    }
    private Packet packet(long period,long id) {
        return jdbc.query("select packet from payroll_finance_handovers where id=? and period_id=?",(r,n)->json.readValue(r.getString(1),Packet.class),id,period)
                .stream().findFirst().orElseThrow(()->new ResourceNotFoundException("Không tìm thấy gói bàn giao."));
    }
    private void authorize(Packet p,String username,Action action) {
        access.authorizeEmployee(username,p.originPeriodId(),p.employeeId(),action);
        access.authorizeEmployee(username,p.targetPeriodId(),p.employeeId(),action);
    }
    private FinanceState finance(Packet p) {
        var adjustments=jdbc.query("""
                select a.id,a.status,a.signed_amount,a.origin_item_id,a.posted_run_id,a.posted_item_id
                from payroll_finance_adjustment_links l join payroll_adjustments a on a.id=l.adjustment_id where l.handover_id=? order by a.id
                """,(r,n)->new Adjustment(r.getLong(1),r.getString(2),r.getBigDecimal(3),r.getLong(4),r.getObject(5,Long.class),r.getObject(6,Long.class)),p.id());
        boolean received=Boolean.TRUE.equals(jdbc.queryForObject("select exists(select from payroll_finance_receipts where handover_id=?)",Boolean.class,p.id()));
        var settlement=jdbc.queryForMap("select outstanding_amount,settlement_status from payroll_outstanding_salaries where payslip_id=?",p.payslipId());
        String status=!received?"PENDING_FINANCE":adjustments.isEmpty()?"RECEIVED_ZERO_DELTA":adjustments.stream().allMatch(a->a.status().equals("POSTED"))?"POSTED_BY_FINANCE":"FINANCE_IN_PROGRESS";
        return new FinanceState(received,status,(BigDecimal)settlement.get("outstanding_amount"),(String)settlement.get("settlement_status"),adjustments);
    }
}
