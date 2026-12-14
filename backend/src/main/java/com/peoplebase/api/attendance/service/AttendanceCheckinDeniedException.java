package com.peoplebase.api.attendance.service;

/** Contextual rejection after the caller's SELF and Protected Target authority was verified. */
public class AttendanceCheckinDeniedException extends org.springframework.security.access.AccessDeniedException {
    public AttendanceCheckinDeniedException(String message) { super(message); }
}
