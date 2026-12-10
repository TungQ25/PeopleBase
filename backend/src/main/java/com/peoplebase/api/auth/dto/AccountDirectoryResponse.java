package com.peoplebase.api.auth.dto;

import java.util.List;

public record AccountDirectoryResponse(List<AccountResponse> items, long total, int page, int size,
                                       Summary summary, Filters filters) {
    public record Summary(long total, long active, long pendingActivation, long locked, long disabled) {}
    public record DepartmentOption(Long id, String name) {}
    public record Filters(List<String> roles, List<DepartmentOption> departments) {}
}
