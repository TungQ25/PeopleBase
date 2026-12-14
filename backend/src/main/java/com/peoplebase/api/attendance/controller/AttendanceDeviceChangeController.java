package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.*;
import com.peoplebase.api.attendance.service.AttendanceDeviceChangeService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class AttendanceDeviceChangeController {
 private final AttendanceDeviceChangeService service;
 @GetMapping("/api/me/attendance/device-change-requests") public java.util.List<Change> own(@RequestParam(required=false) Long beforeId,@RequestParam(defaultValue="20") int limit,Authentication actor){return service.list(true,beforeId,limit,actor.getName());}
 @GetMapping("/api/attendance/device-change-requests") public java.util.List<Change> queue(@RequestParam(required=false) Long beforeId,@RequestParam(defaultValue="20") int limit,Authentication actor){return service.list(false,beforeId,limit,actor.getName());}
 @PostMapping("/api/me/attendance/device-change-requests") public Change draft(@Valid @RequestBody ChangeDraft input,Authentication actor){return service.draft(input,actor.getName());}
 @GetMapping("/api/attendance/device-change-requests/{id}") public Change detail(@PathVariable long id,Authentication actor){return service.detail(id,actor.getName());}
 @GetMapping("/api/attendance/device-change-requests/{id}/review")
 public ChangeReview review(@PathVariable long id, Authentication actor) {
  return service.review(id, actor.getName());
 }
 @PostMapping("/api/attendance/device-change-requests/{id}/commands") public Change act(@PathVariable long id,@Valid @RequestBody ChangeCommand input,Authentication actor){return service.act(id,input,actor.getName());}
}
