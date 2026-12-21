package com.peoplebase.api.payroll.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

public final class PayrollRunDtos {
    private PayrollRunDtos() {}
    public interface Input {
        @JsonAnySetter default void rejectUnknown(String name,Object value) {
            throw new IllegalArgumentException("Trường không được hỗ trợ: "+name);
        }
    }
    public record Execute(@NotNull UUID requestKey,@NotNull @PositiveOrZero Long expectedRevision,
                          @NotNull @Positive Integer expectedSnapshotVersion,
                          @NotBlank @Size(max=2000) String reason) implements Input {}
    public record Change(@NotNull UUID requestKey,@NotNull @PositiveOrZero Long expectedRevision,
                         @NotNull @Positive Integer expectedSnapshotVersion,@NotNull @Positive Integer expectedRunVersion,
                         @NotBlank @Size(max=2000) String reason,@Positive Long evidenceAssetId) implements Input {}
    public record Period(long periodId,String status,long revision,Long currentRunId,Long selectedRunId,
                         Long snapshotId,Integer snapshotVersion,Integer latestRunVersion) {}
    public record Run(long id,int version,long snapshotId,int snapshotVersion,String status,int workflowVersion,
                      String engineVersion,long calculatedById,Instant calculatedAt,Long reviewedById,Instant reviewedAt,Long approvedById,Instant approvedAt,
                      BigDecimal gross,BigDecimal deductions,BigDecimal net,boolean current,boolean selected,boolean complete) {}
    public record Event(long id,String action,long actorId,Instant occurredAt,String reason) {}
    public record Employee(long employeeId,BigDecimal gross,BigDecimal deductions,BigDecimal net) {}
    public record History(Period period,List<Run> items,Integer nextBeforeVersion) {}
    public enum DecisionAction { REVIEW, REJECT, APPROVE }
    public record Decision(Period period,Run run,DecisionAction action,String fingerprint,boolean independent,
                           Long blockingIssueCount) {}
    public record Difference(long previousRunId,long employeeId,BigDecimal previousNet,BigDecimal currentNet,
                             BigDecimal grossDelta,BigDecimal deductionDelta,BigDecimal netDelta) {}
    public record Item(long employeeId,String component,String direction,BigDecimal amount,long sourceReferenceId,String sourceKind,
                       BigDecimal quantity,BigDecimal rate,BigDecimal multiplier,String formula) {}
    public record RunReference(long id, int version, String status, long snapshotId, int snapshotVersion,
                               boolean complete) {}
    public record SalarySegment(LocalDate from, LocalDate toExclusive, int standardMinutes, int payableMinutes,
                                BigDecimal monthlySalary, BigDecimal amount, long sourceReferenceId) {}
    public record WorkSummary(Integer standardMinutes, Long payableMinutes, LocalDate firstPayableDate,
                              LocalDate lastPayableDate) {}
    public record EmployeeDetail(Period period, Run run, Employee employee, long resultId,
                                 LocalDate periodStart, LocalDate periodEnd, LocalDate originalDueDate,
                                 WorkSummary work, List<SalarySegment> salarySegments,
                                 PayrollPayslipDtos.Deductions confirmedDeductions, List<Item> items) {}
    public record Detail(Period period,Run run,List<Employee> employees,List<Event> events,List<Difference> differences,
                         List<Item> items, RunReference previousRun, Long blockingIssueCount) {}
    public record Receipt(long periodId,String status,long revision,Long runId,Integer runVersion,
                          Long snapshotId,Integer snapshotVersion,boolean accepted,String blocker) {}
}
