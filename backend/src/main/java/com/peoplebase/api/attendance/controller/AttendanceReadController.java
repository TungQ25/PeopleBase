package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.AttendanceReadDtos.*;
import com.peoplebase.api.attendance.dto.AttendanceExceptionDtos.*;
import com.peoplebase.api.attendance.entity.AttendanceIssue.Code;
import com.peoplebase.api.attendance.entity.AttendanceIssue.State;
import com.peoplebase.api.attendance.service.AttendanceReadService;

import lombok.RequiredArgsConstructor;

import org.springframework.security.core.Authentication;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/attendance/employees/{employeeId}")
@RequiredArgsConstructor
public class AttendanceReadController {
    private final AttendanceReadService reader;

    @GetMapping("/management-day")
    public ManagementDay managementDay(@PathVariable Long employeeId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate workDate, Authentication actor) {
        return reader.managementDay(employeeId, workDate, actor.getName());
    }

    @GetMapping("/exceptions")
    public ExceptionSearch exceptions(@PathVariable Long employeeId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Code code, @RequestParam(required = false) State state,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size,
            Authentication actor) {
        return reader.exceptions(employeeId, from, to, code, state, page, size, actor.getName());
    }

    @GetMapping("/exceptions/{issueId}/history")
    public ExceptionHistory exceptionHistory(@PathVariable Long employeeId, @PathVariable long issueId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate workDate,
            Authentication actor) {
        return reader.exceptionHistory(employeeId, issueId, workDate, actor.getName());
    }

    @GetMapping("/periods/{periodId}/finalization-readiness")
    public FinalizationReadiness readiness(@PathVariable Long employeeId, @PathVariable long periodId,
            Authentication actor) {
        return reader.readiness(employeeId, periodId, actor.getName());
    }

    @GetMapping("/logs")
    public LogSearch logs(
            @PathVariable Long employeeId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            Authentication actor) {
        return reader.logs(employeeId, from, to, page, size, actor.getName());
    }

    @GetMapping("/logs/{logId}")
    public LogHistory log(
            @PathVariable Long employeeId,
            @PathVariable Long logId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            Authentication actor) {
        return reader.log(employeeId, logId, page, size, actor.getName());
    }

    @GetMapping("/results")
    public CurrentResults current(
            @PathVariable Long employeeId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            Authentication actor) {
        return reader.current(employeeId, from, to, actor.getName());
    }

    @GetMapping("/results/history")
    public CalculationHistory history(
            @PathVariable Long employeeId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            Authentication actor) {
        return reader.history(employeeId, from, to, page, size, actor.getName());
    }

    @GetMapping("/results/runs/{sourceType}/{runId}")
    public CalculationVersion calculation(
            @PathVariable Long employeeId,
            @PathVariable SourceType sourceType,
            @PathVariable Long runId,
            Authentication actor) {
        return reader.calculation(employeeId, sourceType, runId, actor.getName());
    }
}
