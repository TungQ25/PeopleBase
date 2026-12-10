package com.peoplebase.api.employee.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.employee.enums.Gender;
import com.peoplebase.api.organization.enums.ReportingProfile;
import jakarta.validation.constraints.*;

import java.time.LocalDate;

public record EmployeeCreateRequest(
        @NotBlank @Size(max = 75) String firstName,
        @NotBlank @Size(max = 75) String lastName,
        @NotNull @Past LocalDate dateOfBirth,
        @NotNull Gender gender,
        @NotBlank @Size(max = 20) String phone,
        @NotBlank @Email @Size(max = 150) String personalEmail,
        @NotBlank @Size(max = 500) String address,
        @NotBlank @Size(max = 30) String cccdNumber,
        @NotNull LocalDate hireDate,
        @NotNull @Positive Long departmentId,
        @NotNull @Positive Long teamId,
        @NotNull @Positive Long positionId,
        @NotBlank @Size(max = 30) String employeeTypeCode,
        ReportingProfile reportingProfile
) {
    @JsonAnySetter
    public void rejectUnknown(String field, Object value) {
        throw new IllegalArgumentException("Không thể thiết lập trường " + field + " khi tạo hồ sơ.");
    }
}
