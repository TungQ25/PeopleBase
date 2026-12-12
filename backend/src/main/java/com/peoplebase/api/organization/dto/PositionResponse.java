package com.peoplebase.api.organization.dto;

import java.time.LocalDateTime;

public record PositionResponse(
        Long id,
        String code,
        String name,
        String description,
        String responsibilities,
        boolean active,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        String revision
) {
}
