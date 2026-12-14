package com.peoplebase.api.common.exception;

import java.util.Map;

public class BusinessRuleException extends RuntimeException {
    private final Map<String, String> fieldErrors;

    public BusinessRuleException(String message) {
        this(message, Map.of());
    }

    public BusinessRuleException(String message, Map<String, String> fieldErrors) {
        super(message);
        this.fieldErrors = Map.copyOf(fieldErrors);
    }

    public Map<String, String> getFieldErrors() { return fieldErrors; }
}
