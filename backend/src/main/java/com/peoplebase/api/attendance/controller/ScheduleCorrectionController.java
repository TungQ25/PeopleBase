package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.ScheduleCorrectionDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleReconciliationDtos.*;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.PreviewRequest;
import com.peoplebase.api.attendance.service.ScheduleSourceCorrectionService;
import com.peoplebase.api.attendance.service.ScheduleSourceHistoryService;
import com.peoplebase.api.attendance.service.ScheduleSourceReconciliationService;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/attendance")
@RequiredArgsConstructor
public class ScheduleCorrectionController {
    private final ScheduleSourceCorrectionService corrections;
    private final ScheduleSourceHistoryService history;
    private final ScheduleSourceReconciliationService reconciliation;

    @GetMapping("/employees/{employeeId}/scheduled-shifts/corrections/reconciliations")
    public List<Reconciliation> reconciliationHistory(
            @PathVariable Long employeeId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            Authentication actor) {
        return reconciliation.history(employeeId, from, to, actor.getName());
    }

    @PostMapping("/employees/{employeeId}/scheduled-shifts/corrections/reconcile")
    public Reconciliation reconcile(
            @PathVariable Long employeeId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate workDate,
            @RequestBody @Valid ReconcileRequest request,
            Authentication actor) {
        return reconciliation.reconcile(employeeId, workDate, request, actor.getName());
    }

    @GetMapping("/employees/{employeeId}/scheduled-shifts/corrections/reconciliation")
    public Reconciliation currentReconciliation(
            @PathVariable Long employeeId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate workDate, Authentication actor) {
        return reconciliation.current(employeeId, workDate, actor.getName());
    }

    @GetMapping("/employees/{employeeId}/scheduled-shifts/corrections")
    public List<CorrectionHistory> history(
            @PathVariable Long employeeId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            Authentication actor) {
        return history.history(employeeId, new PreviewRequest(from, to), actor.getName());
    }

    @PostMapping("/employees/{employeeId}/scheduled-shifts/corrections")
    public SourceCorrectionResponse correct(
            @PathVariable Long employeeId,
            @RequestBody @Valid CorrectSourceRequest request,
            Authentication actor) {
        return corrections.correct(employeeId, request, actor.getName());
    }

    @PostMapping("/calendar-days/corrections")
    public CalendarCorrectionResponse calendar(
            @RequestBody @Valid CorrectCalendarRequest request, Authentication actor) {
        return corrections.correctCalendar(request, actor.getName());
    }
}
