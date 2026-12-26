package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.MyAttendanceDtos.*;
import com.peoplebase.api.attendance.service.*;
import java.time.LocalDate;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/me/attendance")
public class MyAttendanceController {
    private final MyAttendanceService service;
    private final AttendanceCheckinReadinessService readiness;
    private final MyMissingAttendanceService missing;
    private final MyAttendanceRequestService requests;
    @GetMapping("/requests")
    public com.peoplebase.api.attendance.dto.MyAttendanceRequestDtos.RequestList requests(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue="ALL") String type,
            @RequestParam(required=false) String status,@RequestParam(required=false) String approvalStatus,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor) {
        return requests.list(from,to,type,status,approvalStatus,page,size,actor.getName());
    }
    @GetMapping("/missing-requests/{id}")
    public com.peoplebase.api.attendance.dto.MissingAttendanceDtos.Detail missingDetail(@PathVariable long id,Authentication actor) {
        return requests.missingDetail(id,actor.getName());
    }
    @GetMapping("/missing-requests/{id}/history")
    public com.peoplebase.api.attendance.dto.MissingAttendanceDtos.History missingHistory(@PathVariable long id,Authentication actor) {
        return requests.missingHistory(id,actor.getName());
    }
    @GetMapping("/device-change-requests/{id}")
    public com.peoplebase.api.attendance.dto.MyAttendanceRequestDtos.DeviceDetail deviceDetail(@PathVariable long id,Authentication actor) {
        return requests.deviceDetail(id,actor.getName());
    }
    @GetMapping("/missing-options")
    public MissingOptions missing(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate workDate,
            Authentication actor) {
        return missing.options(workDate,actor.getName());
    }
    @GetMapping("/overview")
    public Overview overview(
            @RequestParam(required=false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required=false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            Authentication actor) {
        return service.overview(from,to,actor.getName());
    }
    @GetMapping("/checkin-readiness")
    public CheckinReadiness readiness(@RequestParam(required=false) Long deviceId,
            @RequestHeader(value="X-Attendance-Device-Key",required=false) String key, HttpServletRequest request, Authentication actor) {
        return readiness.read(deviceId,key,request,actor.getName());
    }
}
