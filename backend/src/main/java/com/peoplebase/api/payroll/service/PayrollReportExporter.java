package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.payroll.dto.PayrollReportDtos.*;
import java.io.*;
import java.util.*;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

@Component
public class PayrollReportExporter {
    private static final ExportSheet SUMMARY = new ExportSheet("Summary",List.of("period_id","period_code","month","run_id",
            "run_version","snapshot_version","currency","employees","gross","deductions","net","outstanding"));
    private static final ExportSheet REVIEWED_SUMMARY = new ExportSheet("Summary",List.of("period_id","period_code","month","run_id",
            "run_version","snapshot_version","currency","employees","gross","deductions","net","outstanding","paid_reconciled","observed_at"));
    private static final ExportSheet PAYSLIPS = new ExportSheet("Payslips",List.of("payslip_id","employee_id","employee_code",
            "gross","deductions","net","outstanding","settlement_status","bhxh","bhyt","bhtn","pit"));
    private static final ExportSheet COMPONENTS = new ExportSheet("Components",List.of("payslip_id","employee_id","component","direction","amount"));

    public List<ExportSheet> sheets(ExportGroup group) {
        if(group==null) return List.of(SUMMARY,PAYSLIPS,COMPONENTS);
        return group==ExportGroup.SUMMARY?List.of(REVIEWED_SUMMARY):List.of(REVIEWED_SUMMARY,PAYSLIPS,COMPONENTS);
    }

    public byte[] workbook(Header header,Totals totals,List<Employee> employees) {
        return workbook(header,totals,employees,null,null);
    }

    public byte[] workbook(Header header,Totals totals,List<Employee> employees,ExportGroup group,java.time.Instant observedAt) {
        try(var book=new XSSFWorkbook(); var out=new ByteArrayOutputStream()) {
            for(var schema:sheets(group)) {
                var sheet=book.createSheet(schema.name());
                row(sheet,0,schema.columns().toArray());
                sheet.createFreezePane(0,1);
            }
            var values=new ArrayList<Object>(List.of(header.periodId(),header.periodCode(),header.month(),header.runId(),header.runVersion(),
                    header.snapshotVersion(),header.currency(),totals.employees(),totals.gross(),totals.deductions(),totals.net(),totals.outstanding()));
            if(group!=null) {
                values.add(totals.net().subtract(totals.outstanding()));
                values.add(observedAt);
            }
            row(book.getSheet("Summary"),1,values.toArray());
            if(group!=ExportGroup.SUMMARY) {
                var slips=book.getSheet("Payslips"); var components=book.getSheet("Components");
                int s=1,c=1;
                for(var e:employees) {
                    row(slips,s++,e.payslipId(),e.employeeId(),e.employeeCode(),e.gross(),e.deductions(),e.net(),e.outstanding(),e.settlementStatus(),
                            e.confirmedDeductions().bhxh(),e.confirmedDeductions().bhyt(),e.confirmedDeductions().bhtn(),e.confirmedDeductions().pit());
                    for(var item:e.components()) row(components,c++,e.payslipId(),e.employeeId(),item.component(),item.direction(),item.amount());
                }
            }
            book.write(out); return out.toByteArray();
        } catch(IOException ex) { throw new ConflictException("Không tạo được báo cáo xuất; vui lòng thử lại toàn yêu cầu."); }
    }
    // Text cells preserve exact VND/IDs and never execute values supplied by a user as spreadsheet formulas.
    private static void row(Sheet sheet,int index,Object... values) {
        var row=sheet.createRow(index);
        for(int i=0;i<values.length;i++) row.createCell(i,CellType.STRING).setCellValue(
                values[i] instanceof java.math.BigDecimal amount?amount.toPlainString():Objects.toString(values[i],""));
    }
}
