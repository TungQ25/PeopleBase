package com.peoplebase.api.employee.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.employee.enums.Gender;
import com.peoplebase.api.common.util.TextNormalizer;
import jakarta.validation.constraints.*;

import java.time.LocalDate;

public record EmployeeUpdateRequest(
        @NotBlank @Size(max = 75) String firstName,
        @NotBlank @Size(max = 75) String lastName,
        @NotNull @Past LocalDate dateOfBirth,
        @NotNull Gender gender,
        @NotBlank @Size(max = 20) String phone,
        @NotBlank @Email @Size(max = 150) String personalEmail,
        @NotBlank @Size(max = 500) String address,
        @Size(max = 30) String cccdNumber,
        @NotNull @PositiveOrZero Long version
) {
    public EmployeeUpdateRequest {
        if (personalEmail != null) personalEmail = TextNormalizer.email(personalEmail);
    }

    @JsonAnySetter
    public void rejectUnknown(String field, Object value) {
        throw new IllegalArgumentException("Không thể cập nhật trường " + field + " qua hồ sơ nhân viên.");
    }
}
