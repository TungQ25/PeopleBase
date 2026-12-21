package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.dto.PayrollPayslipDtos.*;
import com.peoplebase.api.payroll.repository.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.READ_COMMITTED)
public class PayrollEmployeePayslipService {
    private final PayrollPayslipFoundation access;
    private final PayrollPayslipStore slips;
    private final PayrollPayslipDocumentStore documents;
    private final PayrollPayslipArchive archive;
    private final PayrollFoundation payroll;
    public SelfOverview overview(String q,Integer year,SelfSettlementFilter settlement,int page,int limit,String username) {
        if(q.length()>100 || year!=null && (year<1 || year>9999) || page<1 || limit<1 || limit>100)
            throw new BusinessRuleException("Điều kiện tra cứu phiếu lương không hợp lệ.");
        var self=access.self(username);
        var result=slips.selfOverview(self.employeeId(),q.strip(),year,settlement,page,limit);
        payroll.recordAudit(self.actorId(),"PAYSLIP_SELF_OVERVIEW","Employee",self.employeeId(),
                "Employee own published payslip overview",Map.of(),Map.of("grant",self.grant().toString()));
        return result;
    }
    public SelfHistory history(Long before,int limit,String username) {
        if(before!=null && before<1 || limit<1 || limit>100) throw new BusinessRuleException("Con trỏ hoặc giới hạn không hợp lệ.");
        var self=access.self(username); var ids=slips.published(self.employeeId(),before,limit+1);
        var result=ids.stream().limit(limit).map(id->{
            var v=slips.owned(id,self.employeeId()); var current=current(v);
            return new PublishedPayslip(v,published(current));
        }).toList();
        payroll.recordAudit(self.actorId(),"PAYSLIP_SELF_HISTORY","Employee",self.employeeId(),"Employee own published payslip history",Map.of(),Map.of("grant",self.grant().toString()));
        return new SelfHistory(result,ids.size()>limit?result.getLast().version().payslipId():null);
    }
    public SelfDetail detail(long payslip,String username) {
        var self=access.self(username); var v=owned(payslip,self.employeeId()); var current=current(v);
        var segments=slips.calculationSegments(v);
        var detail=slips.detail(v,segments);
        var salary=segments.stream().map(segment->new SelfSalarySegment(segment.from(),segment.toExclusive(),
                segment.payableMinutes(),segment.monthlySalary(),segment.amount())).toList();
        // The V57 balance is the original approved net minus reconciled payments, with reversals restored.
        var balance=detail.settlement()==null?null:detail.settlement().outstanding();
        var paid=balance==null?null:v.net().subtract(balance);
        audit(self,v,"VIEW",current.revision());
        return new SelfDetail(detail,published(current),salary,paid);
    }
    public byte[] download(long payslip,Integer expectedRevision,String username) {
        var self=access.self(username); var v=owned(payslip,self.employeeId()); var current=current(v);
        if(expectedRevision!=null && expectedRevision<1) throw new BusinessRuleException("Phiên bản tài liệu không hợp lệ.");
        if(expectedRevision!=null && expectedRevision!=current.revision())
            throw new ConflictException("Phiếu lương đã có bản phát hành mới. Tải lại chi tiết để xem và tải phiên hiện hành.");
        var bytes=archive.read(documents.asset(payslip,current.revision())); audit(self,v,"DOWNLOAD",current.revision()); return bytes;
    }
    private Version owned(long payslip,long employee) {
        if(payslip<1) throw new BusinessRuleException("Phiếu lương không hợp lệ.");
        return slips.owned(payslip,employee);
    }
    private Document current(Version v) {
        var current=documents.latest(v.payslipId());
        if(!v.complete() || !v.selected() || !"APPROVED".equals(v.runStatus()) || current==null || "WITHDRAW".equals(current.operation()))
            throw new ResourceNotFoundException("Không tìm thấy phiếu lương đã phát hành.");
        return current;
    }
    private static PublishedDocument published(Document d) { return new PublishedDocument(d.revision(),d.templateVersion(),d.recordedAt()); }
    private void audit(PayrollPayslipFoundation.Self self,Version v,String action,int revision) {
        payroll.recordAudit(self.actorId(),"PAYSLIP_SELF_"+action,"PayrollPayslip",v.payslipId(),"Employee own published payslip access",Map.of(),
                Map.of("grant",self.grant().toString(),"documentRevision",Integer.toString(revision)));
    }
}
