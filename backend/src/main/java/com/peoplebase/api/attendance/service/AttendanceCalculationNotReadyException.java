package com.peoplebase.api.attendance.service;

import com.peoplebase.api.common.exception.ConflictException;

/** Expected preparation failure only: no calculation rows have been written. */
final class AttendanceCalculationNotReadyException extends ConflictException {
    private final String code;

    AttendanceCalculationNotReadyException(String code, String message) {
        super(message);
        this.code = code;
    }

    String code() {
        return code;
    }
}
