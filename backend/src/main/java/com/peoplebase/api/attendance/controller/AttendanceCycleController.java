package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.AttendanceCycleDtos.*;
import com.peoplebase.api.attendance.service.AttendanceCycleService;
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
@RequestMapping("/api/attendance/cycles")
@RequiredArgsConstructor
public class AttendanceCycleController {
    private final AttendanceCycleService cycles;

    @GetMapping
    public List<CycleResponse> list(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate effectiveOn,
                                   @RequestParam(required = false) Long scheduleId, Authentication actor) {
        return cycles.list(effectiveOn, scheduleId, actor.getName());
    }

    @GetMapping("/{id}")
    public CycleResponse get(@PathVariable Long id, Authentication actor) { return cycles.get(id, actor.getName()); }

    @PostMapping
    public ResponseEntity<CycleResponse> create(@RequestBody @Valid CycleCreateRequest request, Authentication actor) {
        return ResponseEntity.status(HttpStatus.CREATED).body(cycles.create(request, actor.getName()));
    }
}
