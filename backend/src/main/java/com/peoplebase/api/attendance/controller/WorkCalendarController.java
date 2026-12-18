package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.WorkCalendarDtos.*;
import com.peoplebase.api.attendance.enums.CalendarDayType;
import com.peoplebase.api.attendance.service.WorkCalendarService;
import com.peoplebase.api.attendance.service.WorkCalendarAdjustmentService;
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
@RequestMapping("/api/attendance/calendar-days")
@RequiredArgsConstructor
public class WorkCalendarController {
    private final WorkCalendarService calendar;
    private final WorkCalendarAdjustmentService adjustments;

    @PostMapping("/{id}/adjustments")
    public CalendarDayResponse adjust(@PathVariable Long id,@RequestBody @Valid AdjustCalendarDayRequest request,Authentication actor) {
        return adjustments.adjust(id,request,actor.getName());
    }

    @GetMapping
    public List<CalendarDayResponse> list(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) CalendarDayType type,
            @RequestParam(defaultValue = "false") boolean includeInactive, Authentication actor) {
        return calendar.list(from, to, type, includeInactive, actor.getName());
    }

    @GetMapping("/{id}")
    public CalendarDayResponse get(@PathVariable Long id, Authentication actor) {
        return calendar.get(id, actor.getName());
    }

    @GetMapping("/{id}/revisions")
    public List<CalendarDayResponse> revisions(@PathVariable Long id, Authentication actor) {
        return calendar.revisions(id, actor.getName());
    }

    @PostMapping
    public ResponseEntity<CalendarDayResponse> create(@RequestBody @Valid CreateCalendarDayRequest request, Authentication actor) {
        return ResponseEntity.status(HttpStatus.CREATED).body(calendar.create(request, actor.getName()));
    }
}
