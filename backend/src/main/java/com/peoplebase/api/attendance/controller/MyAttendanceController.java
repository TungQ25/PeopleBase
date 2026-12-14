package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.MyAttendanceDtos.*;
import com.peoplebase.api.attendance.service.*;
import java.time.LocalDate;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/me/attendance")
public class MyAttendanceController {
    private final MyAttendanceService service;
    private final AttendanceCheckinReadinessService readiness;
    private final MyMissingAttendanceService missing;
    @GetMapping("/missing-options")
    public MissingOptions missing(@RequestParam LocalDate workDate, Authentication actor) {
        return missing.options(workDate,actor.getName());
    }
    @GetMapping("/overview")
    public Overview overview(@RequestParam(required=false) LocalDate from, @RequestParam(required=false) LocalDate to, Authentication actor) {
        return service.overview(from,to,actor.getName());
    }
    @GetMapping("/checkin-readiness")
    public CheckinReadiness readiness(@RequestParam(required=false) Long deviceId,
            @RequestHeader(value="X-Attendance-Device-Key",required=false) String key, HttpServletRequest request, Authentication actor) {
        return readiness.read(deviceId,key,request,actor.getName());
    }
}
