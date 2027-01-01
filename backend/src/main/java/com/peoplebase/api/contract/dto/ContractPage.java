package com.peoplebase.api.contract.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.peoplebase.api.contract.enums.ContractStatus;
import com.peoplebase.api.contract.enums.ContractType;
import jakarta.validation.constraints.*;

import java.time.LocalDate;
import java.util.List;

public record ContractPage(List<Item> items, long total, int page, int size, LocalDate today,
                           Summary summary, List<Department> departments, boolean canCreate) {
    public record Filters(@Size(max = 120) String search, ContractStatus status, ContractType type,
                          @Positive Long departmentId, @Min(1) @Max(9999) Integer startYear,
                          Boolean expiringSoon, @Positive Long employeeId,
                          @Min(0) Integer page, @Min(1) @Max(100) Integer size) {}

    public record Summary(long total, long active, long pending, long expiringSoon, long drafts) {}
    public record Department(Long id, String name) {}
    public record Renewal(String sourceCode, LocalDate effectiveEnd, LocalDate suggestedStart,
                          @JsonInclude(JsonInclude.Include.NON_NULL) Long sourceVersion) {}
    public record Finalization(Long version, ContractStatus expectedStatus, LocalDate businessDate, String blocker) {}
    public record Finalized(long id, long version, ContractStatus status) {}
    public record Termination(long version, LocalDate businessDate, boolean approvedLastDay, long gapDays) {}
    public record Activation(Long version, LocalDate businessDate, LocalDate effectiveFrom, long overdueDays, String blocker) {}
    public record Expiration(Long version, LocalDate businessDate, LocalDate effectiveFrom, long overdueDays, String blocker) {}
    public record Actions(Long returnVersion, Long cancelVersion, boolean codeLocked) {}
    public record Detail(@JsonUnwrapped Item item, @JsonInclude(JsonInclude.Include.NON_NULL) Renewal renewal,
                         @JsonInclude(JsonInclude.Include.NON_NULL) Finalization finalization,
                         @JsonInclude(JsonInclude.Include.NON_NULL) Actions actions,
                         @JsonInclude(JsonInclude.Include.NON_NULL) Termination termination,
                         @JsonInclude(JsonInclude.Include.NON_NULL) Activation activation,
                         @JsonInclude(JsonInclude.Include.NON_NULL) Expiration expiration) {}
    public record Item(long id, String code, ContractType type, ContractStatus status,
                       LocalDate signedDate, LocalDate startDate, LocalDate endDate, LocalDate terminationDate,
                       boolean expiringSoon, Long employeeId, String employeeCode, String employeeName, String department,
                       @JsonInclude(JsonInclude.Include.NON_NULL) Long draftVersion) {
        public Item withoutEdit() {
            return new Item(id, code, type, status, signedDate, startDate, endDate, terminationDate,
                    expiringSoon, employeeId, employeeCode, employeeName, department, null);
        }
    }
}
