package com.peoplebase.api.organization.dto;

import java.time.LocalDateTime;

public record DepartmentResponse(
        Long id,
        String code,
        String name,
        String description,
        boolean active,
        boolean hrDepartment,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        boolean canUpdate,
        boolean canCreateEmployee,
        String revision
) {
}
