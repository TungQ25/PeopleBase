package com.peoplebase.api.contract.dto;

import java.time.Instant;

public record ContractDocument(Current current, boolean ready, boolean canUpload) {
    public record Current(String revision, String contentType, long byteSize, Instant uploadedAt) {}
}
