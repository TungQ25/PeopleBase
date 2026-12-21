package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.*;
import com.peoplebase.api.payroll.dto.PayrollReportDtos.*;
import com.peoplebase.api.payroll.repository.PayrollReportStore;
import java.time.Clock;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(propagation=Propagation.REQUIRES_NEW,isolation=Isolation.REPEATABLE_READ)
public class PayrollReportService {
    private final PayrollPayslipFoundation access;
    private final PayrollReportStore store;
    private final PayrollReportExporter exporter;
    private final PayrollFoundation payroll;
    private final Clock clock;
    public Report report(long period,Long employee,Long after,int limit,String purpose,String username) {
        validate(period,employee,after,limit,purpose);
        var authority=authorize(period,employee,username,false);
        var observedAt=clock.instant();
        var header=store.header(period); var totals=store.totals(header.runId(),employee);
        var rows=store.employees(header.runId(),employee,after,limit+1);
        var selected=List.copyOf(rows.subList(0,Math.min(limit,rows.size())));
        audit(authority,header,employee,"PAYROLL_REPORT_VIEW",purpose,null,null);
        return new Report(header,employee,totals,store.components(header.runId(),employee),selected,
                rows.size()>limit?selected.getLast().employeeId():null,
                store.confirmedDeductionTotals(header.runId(),employee,totals.employees()),
                totals.employees()==0?null:totals.net().subtract(totals.outstanding()),observedAt);
    }
    public byte[] export(long period,Long employee,int expectedRunVersion,String purpose,String username) {
        return export(period,employee,expectedRunVersion,null,null,null,purpose,username);
    }
    public ExportPreview previewExport(long period,Long employee,int version,long runId,int snapshot,ExportGroup group,
                                      String purpose,String username) {
        var context=prepareExport(period,employee,version,runId,snapshot,group,purpose,username);
        return new ExportPreview(context.header(),employee,context.totals().employees(),group,exporter.sheets(group));
    }
    public byte[] export(long period,Long employee,int version,Long runId,Integer snapshot,ExportGroup group,
                         String purpose,String username) {
        var context=prepareExport(period,employee,version,runId,snapshot,group,purpose,username);
        var header=context.header();
        var totals=context.totals();
        var rows=group==ExportGroup.SUMMARY?List.<Employee>of():store.employees(header.runId(),employee,null,10001);
        if(group!=ExportGroup.SUMMARY && rows.size()!=totals.employees())
            throw new ConflictException("Báo cáo thiếu dữ liệu phiếu lương đã xác nhận.");
        var bytes=exporter.workbook(header,totals,rows,group,clock.instant());
        audit(context.authority(),header,employee,"PAYROLL_REPORT_EXPORT",purpose,context.export().grant().toString(),group);
        return bytes;
    }
    private record ExportContext(Header header,Totals totals,PayrollPayslipFoundation.Authority authority,
                                 PayrollPayslipFoundation.Authority export) {}
    private ExportContext prepareExport(long period,Long employee,int version,Long runId,Integer snapshot,ExportGroup group,
                                        String purpose,String username) {
        validate(period,employee,null,1,purpose);
        if(version<1 || group!=null && (runId==null || runId<1 || snapshot==null || snapshot<1))
            throw new BusinessRuleException("Cần đúng lần tính và bản chụp để xuất.");
        var authority=authorize(period,employee,username,false);
        var export=authorize(period,employee,username,true);
        var header=store.header(period);
        if(header.runVersion()!=version || (runId!=null && header.runId()!=runId)
                || (snapshot!=null && header.snapshotVersion()!=snapshot))
            throw new ConflictException("Lần tính hoặc bản chụp đã thay đổi. Tra cứu lại báo cáo trước khi xuất.");
        var totals=store.totals(header.runId(),employee);
        if(totals.employees()>10000) throw new ConflictException("Báo cáo xuất vượt 10000 nhân viên; cần lọc phạm vi.");
        if(group!=null && totals.employees()==0) throw new ConflictException("Không có dữ liệu đủ điều kiện xuất.");
        if(group!=null && store.confirmedDeductionTotals(header.runId(),employee,totals.employees())==null)
            throw new ConflictException("Báo cáo thiếu dữ liệu phiếu lương đã xác nhận.");
        return new ExportContext(header,totals,authority,export);
    }
    private PayrollPayslipFoundation.Authority authorize(long period,Long employee,String username,boolean export) {
        var targets=store.targets(period,employee);
        var result=access.staff(username,period,targets,export?"payroll.export":"payroll.view_report",false);
        access.staff(username,period,targets,"payroll.view_payslip",false); return result;
    }
    private void validate(long period,Long employee,Long after,int limit,String purpose) {
        if(period<1 || employee!=null && employee<1 || after!=null && after<1 || limit<1 || limit>100
                || purpose==null || purpose.isBlank() || purpose.length()>2000) throw new BusinessRuleException("Bộ lọc, giới hạn hoặc mục đích không hợp lệ.");
    }
    private void audit(PayrollPayslipFoundation.Authority a,Header h,Long employee,String action,String purpose,String export,ExportGroup group) {
        var data=new LinkedHashMap<String,String>(Map.of("runId",Long.toString(h.runId()),"runVersion",Integer.toString(h.runVersion()),"grant",a.grant().toString()));
        if(employee!=null) data.put("filteredEmployeeId",Long.toString(employee));
        if(a.protectedGrant()!=null) data.put("protectedGrant",a.protectedGrant().toString());
        if(export!=null) data.put("exportGrant",export);
        if(group!=null) {
            data.put("exportGroup",group.name());
            data.put("snapshotVersion",Integer.toString(h.snapshotVersion()));
        }
        payroll.recordAudit(a.actorId(),action,"PayrollPeriod",h.periodId(),purpose.strip(),Map.of(),data);
    }
}
