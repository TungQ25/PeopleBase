package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.MissingAttendanceDtos.*;
import com.peoplebase.api.attendance.service.MissingAttendanceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/attendance/missing-requests")
@RequiredArgsConstructor
public class MissingAttendanceController {
    private final MissingAttendanceService service;

    @PostMapping
    public ResponseEntity<Receipt> submit(@RequestBody @Valid SelfRequest request, Authentication actor) {
        var receipt = service.submitSelf(request, actor.getName());
        return ResponseEntity.status(receipt.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(receipt);
    }
}
