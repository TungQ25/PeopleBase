package com.peoplebase.api.payroll.service;

import static org.assertj.core.api.Assertions.*;
import com.peoplebase.api.payroll.dto.PayrollReportDtos.*;
import com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Deductions;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.util.List;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("legacy")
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
}
