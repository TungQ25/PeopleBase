package com.peoplebase.api.employee.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;

public record EmployeeSelfUpdateRequest(
        @NotBlank @Size(max = 20) String phone,
        @NotBlank @Size(max = 500) String address,
        @Positive Long avatarAssetId,
        @NotNull @PositiveOrZero Long version
) {
    @JsonAnySetter
    public void rejectUnknown(String field, Object value) {
        throw new IllegalArgumentException("Không thể tự cập nhật trường " + field + ".");
    }
}
