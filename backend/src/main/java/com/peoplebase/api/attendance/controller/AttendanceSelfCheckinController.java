package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.*;
import com.peoplebase.api.attendance.service.AttendanceSelfCheckinService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import com.peoplebase.api.attendance.service.AttendanceCheckinDeniedException;
import com.peoplebase.api.common.web.ApiError;
import org.springframework.http.ResponseEntity;
import java.time.LocalDateTime;
import java.util.Map;

@RestController
@RequiredArgsConstructor
public class AttendanceSelfCheckinController {
 private final AttendanceSelfCheckinService service;
 @ExceptionHandler(AttendanceCheckinDeniedException.class)
 public ResponseEntity<ApiError> denied(AttendanceCheckinDeniedException error,HttpServletRequest request) {
  return ResponseEntity.status(403).body(new ApiError(LocalDateTime.now(),403,"FORBIDDEN",error.getMessage(),request.getRequestURI(),Map.of()));
 }
 @PostMapping("/api/me/attendance/self-logs") public SelfLog record(@Valid @RequestBody Checkin input,
   @RequestHeader("X-Attendance-Device-Key") String key,HttpServletRequest request,Authentication actor) {
  return service.record(input,key,request,actor.getName());
 }
}
