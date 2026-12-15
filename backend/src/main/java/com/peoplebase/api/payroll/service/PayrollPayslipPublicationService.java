package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.dto.PayrollPayslipDtos.*;
import com.peoplebase.api.payroll.repository.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.*;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
@RequiredArgsConstructor
public class PayrollPayslipPublicationService {
    private final PlatformTransactionManager transactions;
    private final PayrollRunStore runs;
    private final PayrollPayslipFoundation access;
    private final PayrollPayslipStore slips;
    private final PayrollPayslipDocumentStore documents;
    private final PayrollCommandStore commands;
    private final PayrollPayslipArchive archive;
    private final PayrollPayslipRenderer renderer;
    private final PayrollFoundation payroll;
    private record Request(long employee,int runVersion,Publish change) {}
    public Publication change(@Positive long period,@Positive long employee,@Positive int version,@NotNull @Valid Publish input,String username) {
        var tx=new TransactionTemplate(transactions); tx.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        try { return tx.execute(s->{
            runs.reserve();
            var authority=access.staff(username,period,List.of(employee),"payroll.publish",true);
            access.staff(username,period,List.of(employee),"payroll.view_payslip",false);
            runs.period(period,true); var payload=new Request(employee,version,input);
            var replay=commands.replay(input.requestKey(),period,authority.actorId(),"PAYSLIP_PUBLICATION",payload,Publication.class);
            if(replay.isPresent()) return replay.get();
            var v=slips.version(period,employee,version); requireSelected(v); var detail=slips.detail(v);
            var previous=documents.latest(v.payslipId()); int revision=previous==null?0:previous.revision();
            if(revision!=input.expectedRevision() || revision==Integer.MAX_VALUE) throw new ConflictException("Phiên bản tài liệu đã thay đổi.");
            boolean active=previous!=null && !"WITHDRAW".equals(previous.operation());
            if(input.operation()==Operation.PUBLISH?active:!active) throw new ConflictException("Trạng thái phát hành không phù hợp.");
            var file=input.operation()==Operation.WITHDRAW?null:archive.write(renderer.render(detail,revision+1));
            documents.append(v,revision+1,input.operation(),file,authority.actorId(),input.reason().strip());
            var result=new Publication(period,employee,version,documents.latest(v.payslipId()));
            audit(authority,v,"PAYSLIP_"+input.operation(),input.reason(),revision+1);
            commands.record(input.requestKey(),period,authority.actorId(),"PAYSLIP_PUBLICATION",payload,result); return result;
        }); } catch(org.springframework.dao.ConcurrencyFailureException ex) { throw new ConflictException("Kỳ hoặc tài liệu đang thay đổi; kiểm tra phiên bản và thử lại."); }
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.REPEATABLE_READ)
    public List<Document> history(long period,long employee,int version,Integer before,int limit,String purpose,String username) {
        validateTarget(period,employee,version);
        validate(before,limit,purpose); var authority=access.staff(username,period,List.of(employee),"payroll.view_payslip",false);
        var v=slips.version(period,employee,version); requireSelected(v);
        var result=documents.history(v.payslipId(),null,before,limit); audit(authority,v,"PAYSLIP_DOCUMENT_HISTORY",purpose,0); return result;
    }
    @Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.REPEATABLE_READ)
    public byte[] download(long period,long employee,int version,int revision,String purpose,String username) {
        validateTarget(period,employee,version);
        validate(revision,1,purpose); if(revision<1) throw new BusinessRuleException("Phiên bản tài liệu không hợp lệ.");
        var authority=access.staff(username,period,List.of(employee),"payroll.view_payslip",false);
        var export=access.staff(username,period,List.of(employee),"payroll.export",false);
        var v=slips.version(period,employee,version); requireSelected(v);
        var bytes=archive.read(documents.asset(v.payslipId(),revision));
        audit(authority,v,"PAYSLIP_DOCUMENT_DOWNLOAD",purpose,revision,Map.of("exportGrant",export.grant().toString())); return bytes;
    }
    public static void requireSelected(Version v) {
        if(!v.complete() || !v.selected() || !"APPROVED".equals(v.runStatus())) throw new ConflictException("Chỉ dùng phiếu thuộc Run đầy đủ đã duyệt và được chọn.");
    }
    private void validate(Integer before,int limit,String purpose) {
        if(before!=null && before<1 || limit<1 || limit>100 || purpose==null || purpose.isBlank() || purpose.length()>2000)
            throw new BusinessRuleException("Cần phiên bản, giới hạn và mục đích hợp lệ.");
    }
    private void validateTarget(long period,long employee,int version) {
        if(period<1 || employee<1 || version<1) throw new BusinessRuleException("Cần kỳ, nhân viên và phiên bản hợp lệ.");
    }
    private void audit(PayrollPayslipFoundation.Authority a,Version v,String action,String reason,int revision) {
        audit(a,v,action,reason,revision,Map.of());
    }
    private void audit(PayrollPayslipFoundation.Authority a,Version v,String action,String reason,int revision,Map<String,String> extra) {
        var data=new LinkedHashMap<String,String>(Map.of("employeeId",Long.toString(v.employeeId()),"runVersion",Integer.toString(v.runVersion()),
                "documentRevision",Integer.toString(revision),"grant",a.grant().toString()));
        data.putAll(extra);
        if(a.protectedGrant()!=null) data.put("protectedGrant",a.protectedGrant().toString());
        payroll.recordAudit(a.actorId(),action,"PayrollPayslip",v.payslipId(),reason.strip(),Map.of(),data);
    }
}
