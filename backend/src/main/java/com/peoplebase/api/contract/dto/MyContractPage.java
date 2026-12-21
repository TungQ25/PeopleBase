package com.peoplebase.api.contract.dto;

import com.peoplebase.api.contract.enums.ContractStatus;
import com.peoplebase.api.contract.enums.ContractType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

public record MyContractPage(List<Item> items, long total, int page, int size, Summary summary, Item current) {
    public record Filters(@Size(max = 50) String search, ContractStatus status, ContractType type,
                          @Min(0) Integer page, @Min(1) @Max(100) Integer size) {}

    public record Summary(long total, long active, long pending, long expiringSoon) {}

    public record Item(String code, ContractType type, ContractStatus status, LocalDate signedDate,
                       LocalDate startDate, LocalDate endDate, LocalDate terminationDate, boolean expiringSoon) {}
}
