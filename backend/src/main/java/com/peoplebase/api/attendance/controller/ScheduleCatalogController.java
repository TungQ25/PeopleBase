package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.ScheduleCatalogDtos.*;
import com.peoplebase.api.attendance.service.ScheduleCatalogService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/attendance")
@RequiredArgsConstructor
public class ScheduleCatalogController {
    private final ScheduleCatalogService catalogs;

    @GetMapping("/shifts")
    public List<ShiftResponse> shifts(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate effectiveOn,
            Authentication actor) {
        return catalogs.listShifts(effectiveOn, actor.getName());
    }

    @GetMapping("/shifts/{id}")
    public ShiftResponse shift(@PathVariable Long id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate effectiveOn,
            Authentication actor) {
        return catalogs.getShift(id, effectiveOn, actor.getName());
    }

    @PostMapping("/shifts")
    public ResponseEntity<ShiftResponse> createShift(@RequestBody @Valid ShiftCreateRequest request, Authentication actor) {
        return ResponseEntity.status(HttpStatus.CREATED).body(catalogs.createShift(request, actor.getName()));
    }

    @GetMapping("/work-schedules")
    public List<WorkScheduleResponse> schedules(Authentication actor) {
        return catalogs.listSchedules(actor.getName());
    }

    @GetMapping("/work-schedules/{id}")
    public WorkScheduleResponse schedule(@PathVariable Long id, Authentication actor) {
        return catalogs.getSchedule(id, actor.getName());
    }

    @PostMapping("/work-schedules")
    public ResponseEntity<WorkScheduleResponse> createSchedule(@RequestBody @Valid WorkScheduleCreateRequest request,
                                                               Authentication actor) {
        return ResponseEntity.status(HttpStatus.CREATED).body(catalogs.createSchedule(request, actor.getName()));
    }
}
