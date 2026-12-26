package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.AttendanceDeviceDtos.*;
import com.peoplebase.api.attendance.service.AttendanceDeviceChangeService;
import com.peoplebase.api.attendance.service.AttendanceRequestQueue;
import com.peoplebase.api.workflow.enums.WorkflowRequestStatus;
import java.time.LocalDate;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class AttendanceDeviceChangeController {
 private final AttendanceDeviceChangeService service;
 private final AttendanceRequestQueue queues;
 @GetMapping("/api/attendance/device-change-requests/queue")
 public AttendanceRequestQueue.Queue managementQueue(@RequestParam(required=false) String search,
     @RequestParam(required=false) WorkflowRequestStatus status,@RequestParam(required=false) Long departmentId,
     @RequestParam(required=false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate submittedDate,
            @RequestParam(defaultValue="0") int page,
     @RequestParam(defaultValue="20") int size,Authentication actor) {
  return queues.list(AttendanceRequestQueue.Kind.DEVICE,search,status,departmentId,submittedDate,page,size,actor.getName());
 }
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
