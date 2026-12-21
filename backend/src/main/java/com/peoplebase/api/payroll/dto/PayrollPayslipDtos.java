package com.peoplebase.api.payroll.dto;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import jakarta.validation.constraints.*;

public final class PayrollPayslipDtos {
    private PayrollPayslipDtos() {}
    public record Version(long payslipId,long periodId,String periodCode,long employeeId,long runId,int runVersion,
                          int snapshotVersion,String runStatus,boolean selected,boolean complete,
                          LocalDate periodStart,LocalDate periodEnd,LocalDate originalDueDate,
                          BigDecimal gross,BigDecimal deductions,BigDecimal net) {}
    public record History(List<Version> items,Integer nextBeforeRunVersion) {}
    public record ManagedVersion(Version version,Document latestDocument,Settlement settlement) {}
    public record ManagementPage(long periodId,List<ManagedVersion> items,Long nextBeforeId) {}
    public enum PublicationReadiness { UNAPPROVED, NOT_SELECTED, MISSING_PERMISSION, ALREADY_PUBLISHED, READY }
    public record ManagementDetail(Detail payslip,List<PayrollRunDtos.SalarySegment> salarySegments,
                                   Document latestDocument,PublicationReadiness publicationReadiness) {}
    public record Line(long id,String component,String direction,BigDecimal amount,long sourceReferenceId,
                       String sourceKind,BigDecimal quantity,BigDecimal rate,BigDecimal multiplier,String formula) {}
    public record Segment(LocalDate from,LocalDate toExclusive,int standardMinutes,int payableMinutes,BigDecimal amount) {}
    public record Credit(LocalDate date,String slot,int standardMinutes,int payableMinutes,String reason) {}
    public record Settlement(BigDecimal outstanding,String status) {}
    public record Deductions(BigDecimal bhxh,BigDecimal bhyt,BigDecimal bhtn,BigDecimal pit) {}
    public record Detail(Version version,String currency,Integer standardMinutes,int payableMinutes,List<Segment> salarySegments,
                         List<Credit> workCredits,List<Line> items,Deductions confirmedDeductions,Settlement settlement) {}
    public record Source(long referenceId,String kind,LocalDate workDate,Long assignmentId,Long contractId,Long compensationId,
                         Long attendanceVersionId,Long leaveRequestId,Long overtimeDetailId,Long bonusProposalId,Integer bonusVersion,
                         Long manualInputId,Integer deductionVersion) {}
    public enum Operation { PUBLISH,REPLACE,WITHDRAW }
    public record Publish(@NotNull UUID requestKey,@NotNull @PositiveOrZero Integer expectedRevision,@NotNull Operation operation,
                          @NotBlank @Size(max=2000) String reason) implements PayrollRunDtos.Input {}
    public record Document(long payslipId,int revision,String operation,String templateVersion,Instant recordedAt,Long actorId) {}
    public record Publication(long periodId,long employeeId,int runVersion,Document document) {}
    public record PublishedDocument(int revision,String templateVersion,Instant publishedAt) {}
    public record PublishedPayslip(Version version,PublishedDocument document) {}
    public record SelfHistory(List<PublishedPayslip> items,Long nextBeforeId) {}
    public enum SelfSettlementFilter { OUTSTANDING, OVERDUE, SETTLED, UNKNOWN }
    public record SelfSummary(long payslipId,String periodCode,LocalDate periodStart,LocalDate periodEnd,
                              BigDecimal gross,BigDecimal deductions,BigDecimal net,Instant publishedAt,
                              BigDecimal outstanding,String settlementStatus) {}
    public record SelfEarning(String component,BigDecimal amount) {}
    public record SelfOverview(long employeeId,long publishedCount,long matchedCount,int page,List<Integer> years,
                               SelfSummary latest,List<SelfEarning> earnings,List<SelfSummary> items) {}
    public record SelfSalarySegment(LocalDate from,LocalDate toExclusive,int payableMinutes,BigDecimal monthlySalary,
                                    BigDecimal amount) {}
    public record SelfDetail(Detail payslip,PublishedDocument document,List<SelfSalarySegment> salarySegments,
                             BigDecimal totalPaid) {}

    public record PublishedVersion(long payslipId, long employeeId, long periodId, String periodCode,
                                   int runVersion, int snapshotVersion, boolean selected, LocalDate periodStart,
                                   LocalDate periodEnd, Document latestDocument) {}
    public record PublishedHistory(List<PublishedVersion> items, Integer nextBeforeRunVersion) {}
    public record PublishedLine(long id, String component, String direction, String amount, String rate,
                                long sourceReferenceId, String sourceKind) {}
    public record PublishedDetail(PublishedVersion version, String currency, Integer standardMinutes,
                                  int payableMinutes, String gross, String deductions, String net,
                                  List<PublishedLine> items, List<Document> documents, Integer nextBeforeDocumentRevision) {}
}
