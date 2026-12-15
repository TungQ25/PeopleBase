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
    public byte[] workbook(Header header,Totals totals,List<Employee> employees) {
        try(var book=new XSSFWorkbook(); var out=new ByteArrayOutputStream()) {
            var summary=book.createSheet("Summary");
            row(summary,0,"period_id","period_code","month","run_id","run_version","snapshot_version","currency","employees","gross","deductions","net","outstanding");
            row(summary,1,header.periodId(),header.periodCode(),header.month(),header.runId(),header.runVersion(),header.snapshotVersion(),header.currency(),
                    totals.employees(),totals.gross(),totals.deductions(),totals.net(),totals.outstanding());
            var slips=book.createSheet("Payslips"); var components=book.createSheet("Components");
            row(slips,0,"payslip_id","employee_id","employee_code","gross","deductions","net","outstanding","settlement_status","bhxh","bhyt","bhtn","pit");
            row(components,0,"payslip_id","employee_id","component","direction","amount");
            int s=1,c=1;
            for(var e:employees) {
                row(slips,s++,e.payslipId(),e.employeeId(),e.employeeCode(),e.gross(),e.deductions(),e.net(),e.outstanding(),e.settlementStatus(),
                        e.confirmedDeductions().bhxh(),e.confirmedDeductions().bhyt(),e.confirmedDeductions().bhtn(),e.confirmedDeductions().pit());
                for(var item:e.components()) row(components,c++,e.payslipId(),e.employeeId(),item.component(),item.direction(),item.amount());
            }
            for(var sheet:List.of(summary,slips,components)) sheet.createFreezePane(0,1);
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
