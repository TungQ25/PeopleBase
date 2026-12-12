package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.AttendancePolicyDtos.*;
import com.peoplebase.api.attendance.service.AttendancePolicyService;

import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/attendance/policies")
@RequiredArgsConstructor
public class AttendancePolicyController {
    private final AttendancePolicyService policies;

    @GetMapping
    public List<PolicyResponse> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate effectiveOn,
            Authentication actor) {
        return policies.list(effectiveOn, actor.getName());
    }

    @GetMapping("/{id}")
    public PolicyResponse get(@PathVariable Long id, Authentication actor) {
        return policies.get(id, actor.getName());
    }

    @PostMapping
    public ResponseEntity<PolicyResponse> create(
            @RequestBody @Valid PolicyWriteRequest request, Authentication actor) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(policies.create(request, actor.getName()));
    }

    @PostMapping("/{id}/revisions")
    public ResponseEntity<PolicyResponse> revise(
            @PathVariable Long id,
            @RequestBody @Valid PolicyWriteRequest request,
            Authentication actor) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(policies.revise(id, request, actor.getName()));
    }
}
