package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.payroll.dto.PayrollPayslipDtos.*;
import com.peoplebase.api.payroll.repository.PayrollPayslipStore;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(isolation=Isolation.REPEATABLE_READ,propagation=Propagation.REQUIRES_NEW)
public class PayrollPayslipQueryService {
    private final PayrollPayslipFoundation access;
    private final PayrollPayslipStore store;
    private final PayrollFoundation payroll;
    public History history(long period,long employee,Integer before,int limit,String purpose,String username) {
        validate(period,employee,purpose);
        if(limit<1 || limit>100 || before!=null && before<1) throw new BusinessRuleException("Con trỏ hoặc giới hạn không hợp lệ.");
        var authority=access.staff(username,period,List.of(employee),"payroll.view_payslip",false);
        var rows=store.versions(period,employee,null,before,limit+1);
        var selected=List.copyOf(rows.subList(0,Math.min(rows.size(),limit)));
        audit(authority,period,employee,"HISTORY",purpose);
        return new History(selected,rows.size()>limit?selected.getLast().runVersion():null);
    }
    public Detail detail(long period,long employee,int version,String purpose,String username) {
        validate(period,employee,purpose);
        if(version<1) throw new BusinessRuleException("Phiên bản không hợp lệ.");
        var authority=access.staff(username,period,List.of(employee),"payroll.view_payslip",false);
        var result=store.detail(store.version(period,employee,version));
        audit(authority,result.version().payslipId(),employee,"VIEW",purpose); return result;
    }
    public Source source(long period,long employee,int version,long reference,String purpose,String username) {
        validate(period,employee,purpose);
        if(version<1 || reference<1) throw new BusinessRuleException("Phiên bản hoặc nguồn không hợp lệ.");
        var authority=access.staff(username,period,List.of(employee),"payroll.view_payslip",false);
        var v=store.version(period,employee,version); store.detail(v);
        var source=store.source(v.payslipId(),reference); var sourceAuthority=access.source(username,period,employee,source.kind());
        var evidence=new LinkedHashMap<String,String>(Map.of("sourceReferenceId",Long.toString(reference),"sourceGrant",sourceAuthority.grant().toString()));
        if(sourceAuthority.protectedGrant()!=null) evidence.put("sourceProtectedGrant",sourceAuthority.protectedGrant().toString());
        audit(authority,v.payslipId(),employee,"SOURCE_VIEW",purpose,evidence); return source;
    }
    private void validate(long period,long employee,String purpose) {
        if(period<1 || employee<1 || purpose==null || purpose.isBlank() || purpose.length()>2000)
            throw new BusinessRuleException("Cần kỳ, nhân viên và mục đích tra cứu hợp lệ.");
    }
    private void audit(PayrollPayslipFoundation.Authority a,long id,long employee,String action,String purpose) {
        audit(a,id,employee,action,purpose,Map.of());
    }
    private void audit(PayrollPayslipFoundation.Authority a,long id,long employee,String action,String purpose,Map<String,String> extra) {
        var data=new LinkedHashMap<String,String>(); data.put("employeeId",Long.toString(employee)); data.put("grant",a.grant().toString());
        data.putAll(extra);
        if(a.protectedGrant()!=null) data.put("protectedGrant",a.protectedGrant().toString());
        payroll.recordAudit(a.actorId(),"PAYSLIP_"+action,"HISTORY".equals(action)?"PayrollPeriod":"PayrollPayslip",id,purpose.strip(),Map.of(),data);
    }
}
