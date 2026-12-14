package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.*;
import com.peoplebase.api.attendance.service.AttendanceSelfCheckinService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class AttendanceSelfCheckinController {
 private final AttendanceSelfCheckinService service;
 @PostMapping("/api/me/attendance/self-logs") public SelfLog record(@Valid @RequestBody Checkin input,
   @RequestHeader("X-Attendance-Device-Key") String key,HttpServletRequest request,Authentication actor) {
  return service.record(input,key,request,actor.getName());
 }
}
