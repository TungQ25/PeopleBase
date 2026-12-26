package com.peoplebase.api.attendance.controller;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.peoplebase.api.attendance.service.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class AttendanceAutomationController {
    private final AttendanceAutomationQueue queue;
    private final AttendanceAutomationService service;
    private final ScheduleConsumerReconciliationService consumers;
    public record Enqueue(@NotNull UUID requestKey,@NotNull LocalDate from,@NotNull LocalDate to,@NotBlank @Size(max=2000) String reason) {
        @JsonAnySetter public void unknown(String key,Object value){throw new IllegalArgumentException("Trường không được hỗ trợ: "+key);}
    }
    @PostMapping("/api/attendance/employees/{employee}/automation")
    public List<Long> enqueue(@PathVariable long employee,@Valid @RequestBody Enqueue input,Authentication actor) {
        return queue.enqueue(employee,input.from(),input.to(),input.requestKey(),input.reason(),actor.getName());
    }
    @GetMapping("/api/attendance/employees/{employee}/automation")
    public List<AttendanceAutomationQueue.TaskStatus> status(@PathVariable long employee,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, Authentication actor) {
        return queue.status(employee,from,to,actor.getName());
    }
    @PostMapping("/api/attendance/automation/process")
    public AttendanceAutomationService.Batch process(@RequestParam(defaultValue="25") int limit,Authentication actor) {
        return service.drain(limit,actor.getName());
    }
    @GetMapping("/api/attendance/employees/{employee}/schedule-source-impact")
    public ScheduleConsumerReconciliationService.Impact impact(@PathVariable long employee,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date, Authentication actor) {
        return consumers.read(employee,date,actor.getName());
    }
}
