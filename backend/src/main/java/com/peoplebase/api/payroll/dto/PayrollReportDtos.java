package com.peoplebase.api.payroll.dto;

import com.peoplebase.api.payroll.dto.PayrollPayslipDtos.Deductions;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

public final class PayrollReportDtos {
    private PayrollReportDtos() {}
    public record Header(long periodId,String periodCode,String month,long runId,int runVersion,int snapshotVersion,String currency) {}
    public record Totals(long employees,BigDecimal gross,BigDecimal deductions,BigDecimal net,BigDecimal outstanding) {}
    public record Component(String component,String direction,BigDecimal amount) {}
    public record Employee(long payslipId,long employeeId,String employeeCode,BigDecimal gross,BigDecimal deductions,
                           BigDecimal net,BigDecimal outstanding,String settlementStatus,Deductions confirmedDeductions,List<Component> components) {}
    public record Report(Header header,Long filteredEmployeeId,Totals totals,List<Component> componentTotals,List<Employee> employees,
                         Long nextAfterEmployeeId,Deductions confirmedDeductionTotals,BigDecimal paidReconciled,Instant observedAt) {}
    public enum ExportGroup { SUMMARY, BREAKDOWN }
    public record ExportSheet(String name,List<String> columns) {}
    public record ExportPreview(Header header,Long filteredEmployeeId,long employeeCount,ExportGroup group,List<ExportSheet> sheets) {}
}
