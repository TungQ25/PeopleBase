package com.peoplebase.api.payroll.service;

import static org.assertj.core.api.Assertions.*;
import com.peoplebase.api.payroll.dto.PayrollReportDtos.*;
import com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Deductions;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class PayrollReportExporterTests {
    @Test void exportsExactLargeAmountsAndTreatsFormulaLikeLabelsAsText() throws Exception {
        var amount=new BigDecimal("9007199254740993");
        var header=new Header(1,"=HYPERLINK(\"bad\")","2031-02",2,3,4,"VND");
        var totals=new Totals(1,amount,BigDecimal.ZERO,amount,amount);
        var employee=new Employee(5,6,"@malicious",amount,BigDecimal.ZERO,amount,amount,"OUTSTANDING",
                new Deductions(BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO),List.of(new Component("BASE_SALARY","EARNING",amount)));
        byte[] bytes=new PayrollReportExporter().workbook(header,totals,List.of(employee));
        try(var book=new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(book.getSheet("Summary").getRow(1).getCell(1).getCellType()).isEqualTo(CellType.STRING);
            assertThat(book.getSheet("Summary").getRow(1).getCell(1).getStringCellValue()).isEqualTo(header.periodCode());
            assertThat(book.getSheet("Payslips").getRow(1).getCell(2).getCellType()).isEqualTo(CellType.STRING);
            assertThat(book.getSheet("Components").getRow(1).getCell(4).getStringCellValue()).isEqualTo(amount.toPlainString());
        }
    }

    @Test void breakdownReconcilesBothPayslipsWithSummaryAndComponentRows() throws Exception {
        var header = new Header(1, "FEB", "2031-02", 2, 3, 4, "VND");
        var totals = new Totals(2, new BigDecimal("3000"), new BigDecimal("300"),
                new BigDecimal("2700"), new BigDecimal("900"));
        var employees = List.of(employee(8, 11, 1000, 100, 900), employee(9, 12, 2000, 200, 0));
        var bytes = new PayrollReportExporter().workbook(header, totals, employees,
                ExportGroup.BREAKDOWN, Instant.parse("2031-03-02T08:00:00Z"));
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var summary = book.getSheet("Summary").getRow(1);
            var slips = book.getSheet("Payslips");
            var components = book.getSheet("Components");
            assertThat(slips.getLastRowNum()).isEqualTo(2);
            assertThat(components.getLastRowNum()).isEqualTo(4);
            assertThat(summary.getCell(12).getStringCellValue()).isEqualTo("1800");
            for (int i = 1; i <= 2; i++) {
                var slip = slips.getRow(i);
                var employee = employees.get(i - 1);
                assertThat(slip.getCell(0).getStringCellValue()).isEqualTo(Long.toString(employee.payslipId()));
                assertThat(slip.getCell(5).getStringCellValue()).isEqualTo(employee.net().toPlainString());
                for (int j = 0; j < 2; j++) {
                    var row = components.getRow(2 * i - 1 + j);
                    assertThat(row.getCell(0).getStringCellValue()).isEqualTo(slip.getCell(0).getStringCellValue());
                    assertThat(row.getCell(1).getStringCellValue()).isEqualTo(Long.toString(employee.employeeId()));
                    assertThat(row.getCell(4).getStringCellValue()).isEqualTo(slip.getCell(3 + j).getStringCellValue());
                }
            }
            for (int col = 3; col <= 6; col++) {
                var sum = new BigDecimal(slips.getRow(1).getCell(col).getStringCellValue())
                        .add(new BigDecimal(slips.getRow(2).getCell(col).getStringCellValue()));
                assertThat(sum).isEqualByComparingTo(summary.getCell(col + 5).getStringCellValue());
            }
        }
    }

    private Employee employee(long slip, long id, long gross, long tax, long outstanding) {
        var salary = BigDecimal.valueOf(gross);
        var pit = BigDecimal.valueOf(tax);
        return new Employee(slip, id, "E" + id, salary, pit, salary.subtract(pit), BigDecimal.valueOf(outstanding),
                outstanding == 0 ? "SETTLED" : "OUTSTANDING",
                new Deductions(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, pit),
                List.of(new Component("BASE_SALARY", "EARNING", salary), new Component("PIT", "DEDUCTION", pit)));
    }

    @Test void reviewedSummaryContainsOnlyApprovedAggregateColumns() throws Exception {
        var header=new Header(1,"FEB","2031-02",2,3,4,"VND");
        var observedAt=Instant.parse("2031-03-02T08:00:00Z");
        var totals=new Totals(2,new BigDecimal("1000"),new BigDecimal("200"),new BigDecimal("800"),new BigDecimal("300"));
        var exporter=new PayrollReportExporter();
        var preview=exporter.sheets(ExportGroup.SUMMARY).getFirst();
        var bytes=exporter.workbook(header,totals,List.of(),ExportGroup.SUMMARY,observedAt);
        try(var book=new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(book.getNumberOfSheets()).isOne();
            var sheet=book.getSheet(preview.name());
            var columns=new java.util.ArrayList<String>();
            for(var cell:sheet.getRow(0)) columns.add(cell.getStringCellValue());
            assertThat(columns).containsExactlyElementsOf(preview.columns());
            assertThat(sheet.getRow(1).getCell(12).getStringCellValue()).isEqualTo("500");
            assertThat(sheet.getRow(1).getCell(13).getStringCellValue()).isEqualTo(observedAt.toString());
        }
    }
}
