package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.AttendanceOverviewDtos.*;
import com.peoplebase.api.attendance.dto.AttendanceReadDtos.Page;
import com.peoplebase.api.attendance.enums.AttendanceSlot;
import com.peoplebase.api.attendance.service.AttendanceOverviewService;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/attendance")
public class AttendanceOverviewController {
    private final AttendanceOverviewService overview;

    @GetMapping("/manual-targets")
    public Page<EmployeeRef> manualTargets(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate workDate,
            @RequestParam(required = false) String search, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size, Authentication actor) {
        return overview.manualTargets(workDate,search,page,size,actor.getName());
    }

    @GetMapping("/daily-overview")
    public Overview daily(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate workDate,
                          @RequestParam(required = false) Long departmentId,
                          @RequestParam(required = false) String search, @RequestParam(required = false) AttendanceSlot slot,
                          @RequestParam(required = false) Completion completion, @RequestParam(required = false) Presence presence,
                          @RequestParam(required = false) IssueStatus issue, @RequestParam(defaultValue = "0") int page,
                          @RequestParam(defaultValue = "10") int size, Authentication actor) {
        return overview.daily(workDate,departmentId,search,slot,completion,presence,issue,page,size,actor.getName());
    }
}
