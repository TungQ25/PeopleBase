package com.peoplebase.api.organization.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.employee.dto.EmployeeCreateRequest;
import com.peoplebase.api.employee.enums.Gender;
import com.peoplebase.api.organization.enums.ManagementLevel;
import jakarta.validation.constraints.*;

import java.time.LocalDate;

public final class LeadershipCommands {
    private LeadershipCommands() {}

    public interface Command {
        @JsonAnySetter
        default void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không hợp lệ trong quyết định.");
        }
    }

    public record InitializeCeo(
            @NotBlank @Size(max = 75) String firstName, @NotBlank @Size(max = 75) String lastName,
            @NotNull @Past LocalDate dateOfBirth, @NotNull Gender gender,
            @NotBlank @Size(max = 20) String phone, @NotBlank @Email @Size(max = 150) String personalEmail,
            @NotBlank @Size(max = 500) String address, @NotBlank @Size(max = 30) String cccdNumber,
            @NotNull LocalDate hireDate, @NotNull @Positive Long positionId,
            @NotBlank @Size(max = 30) String employeeTypeCode,
            @NotNull @AssertTrue Boolean confirmed, @NotBlank @Size(max = 2000) String reason) implements Command {
        public EmployeeCreateRequest profile() {
            return new EmployeeCreateRequest(firstName, lastName, dateOfBirth, gender, phone, personalEmail,
                    address, cccdNumber, hireDate, null, null, positionId, employeeTypeCode, null);
        }
    }

    public record DesignateHr(@NotNull @AssertTrue Boolean confirmed,
                              @NotBlank @Size(max = 2000) String reason) implements Command {}

    public record Appoint(@NotNull @Positive Long employeeId, @Positive Long teamId,
                          @NotNull LocalDate effectiveFrom, LocalDate effectiveTo,
                          @NotNull @AssertTrue Boolean confirmed, @NotBlank @Size(max = 2000) String reason,
                          Boolean confirmHrManagerGrant) implements Command {}

    public record Terminate(@NotNull @Positive Long employeeId, @NotNull LocalDate effectiveTo,
                            @NotNull @AssertTrue Boolean confirmed, @NotBlank @Size(max = 2000) String reason,
                            Boolean confirmHrManagerEnd) implements Command {}

    public record Revision(LocalDate businessDate, String revisionToken) {}
    public record OfficeDecision(Long appointmentId, Long employeeId, Long departmentId, Long teamId,
                                 ManagementLevel managementLevel, LocalDate effectiveFrom, LocalDate effectiveTo,
                                 Long hrManagerGrantId) {}
}
