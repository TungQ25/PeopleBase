package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.payroll.dto.PayrollPayslipDtos.*;
import com.peoplebase.api.payroll.dto.PayrollRunDtos.SalarySegment;
import com.peoplebase.api.payroll.repository.PayrollPayslipStore;
import com.peoplebase.api.payroll.repository.PayrollPayslipDocumentStore;
import java.math.BigDecimal;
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
    private final PayrollPayslipDocumentStore documents;
    private final PayrollFoundation payroll;

    public ManagementPage management(long period,Long employee,Long before,int limit,String purpose,String username) {
        if (period<1 || employee!=null && employee<1 || before!=null && before<1 || limit<1 || limit>100
                || purpose==null || purpose.isBlank() || purpose.length()>2000)
            throw new BusinessRuleException("Cần kỳ, mục đích và điều kiện tra cứu hợp lệ.");
        var scope=access.managementScope(username,period,employee==null?store.employees(period):List.of(),employee);
        var rows=store.management(period,scope.authorities().keySet(),before,limit+1);
        var items=List.copyOf(rows.subList(0,Math.min(limit,rows.size())));
        var visible=items.stream().map(row->row.version().employeeId()).distinct().toList();
        var grants=new LinkedHashMap<String,String>();
        for (long target : visible) {
            var a=scope.authorities().get(target);
            grants.put(Long.toString(target),a.grant().toString());
            if(a.protectedGrant()!=null) grants.put("protected:"+target,a.protectedGrant().toString());
        }
        payroll.recordAudit(scope.actorId(),"PAYSLIP_MANAGEMENT_LIST","PayrollPeriod",period,purpose.strip(),Map.of(),grants);
        return new ManagementPage(period,items,rows.size()>limit?items.getLast().version().payslipId():null);
    }

    public ManagementDetail managementDetail(long period,long employee,int version,String purpose,String username) {
        validate(period,employee,purpose);
        if (version<1) throw new BusinessRuleException("Phiên bản không hợp lệ.");
        var authority=access.managementScope(username,period,List.of(),employee).authorities().get(employee);
        var v=store.version(period,employee,version);
        List<SalarySegment> segments=v.complete()?store.calculationSegments(v):List.of();
        var detail=store.detail(v,segments);
        var document=documents.latest(v.payslipId());
        var readiness=!"APPROVED".equals(v.runStatus())?PublicationReadiness.UNAPPROVED
                : !v.selected()?PublicationReadiness.NOT_SELECTED
                : !access.canPublish(username,period,employee)?PublicationReadiness.MISSING_PERMISSION
                : document!=null && !"WITHDRAW".equals(document.operation())?PublicationReadiness.ALREADY_PUBLISHED
                : PublicationReadiness.READY;
        audit(authority,v.payslipId(),employee,"VIEW",purpose,Map.of("view","management"));
        return new ManagementDetail(detail,segments,document,readiness);
    }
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

    public PublishedHistory publishedHistory(long period, long employee, Integer before, int limit,
                                              String purpose, String username) {
        validate(period, employee, purpose);
        if (limit < 1 || limit > 100 || before != null && before < 1)
            throw new BusinessRuleException("Con trỏ hoặc giới hạn không hợp lệ.");
        var authority = access.staff(username, period, List.of(employee), "payroll.view_payslip", false);
        var rows = store.publishedVersions(period, employee, null, before, limit + 1);
        var items = rows.stream().limit(limit).map(v -> publishedVersion(v, documents.latest(v.payslipId()))).toList();
        audit(authority, period, employee, "HISTORY", purpose, Map.of("publishedHistory", "true"));
        return new PublishedHistory(items, rows.size() > limit ? items.getLast().runVersion() : null);
    }

    public PublishedDetail publishedDetail(long period, long employee, int version, Integer beforeDocumentRevision,
                                            String purpose, String username) {
        validate(period, employee, purpose);
        if (version < 1 || beforeDocumentRevision != null && beforeDocumentRevision < 1)
            throw new BusinessRuleException("Phiên bản không hợp lệ.");
        var authority = access.staff(username, period, List.of(employee), "payroll.view_payslip", false);
        var v = store.publishedVersions(period, employee, version, null, 1).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy phiên bản phiếu đã phát hành."));
        var result = store.detail(v);
        var events = documents.history(v.payslipId(), null, beforeDocumentRevision, 21);
        var items = List.copyOf(events.subList(0, Math.min(20, events.size())));
        var latest = beforeDocumentRevision == null ? items.getFirst() : documents.latest(v.payslipId());
        audit(authority, v.payslipId(), employee, "VIEW", purpose, Map.of("publishedHistory", "true"));
        return new PublishedDetail(publishedVersion(v, latest), result.currency(), result.standardMinutes(),
                result.payableMinutes(), decimal(v.gross()), decimal(v.deductions()), decimal(v.net()),
                result.items().stream().map(line -> new PublishedLine(line.id(), line.component(), line.direction(),
                        decimal(line.amount()), decimal(line.rate()),
                        line.sourceReferenceId(), line.sourceKind())).toList(), items,
                events.size() > 20 ? items.getLast().revision() : null);
    }

    private PublishedVersion publishedVersion(Version v, Document latest) {
        return new PublishedVersion(v.payslipId(), v.employeeId(), v.periodId(), v.periodCode(), v.runVersion(),
                v.snapshotVersion(), v.selected(), v.periodStart(), v.periodEnd(), latest);
    }

    private static String decimal(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros().toPlainString();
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
