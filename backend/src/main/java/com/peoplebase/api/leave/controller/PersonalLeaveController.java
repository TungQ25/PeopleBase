package com.peoplebase.api.leave.controller;

import com.peoplebase.api.leave.service.PersonalLeaveService;
import com.peoplebase.api.leave.service.LeaveQueryService;
import com.peoplebase.api.leave.dto.LeaveQueryDtos.PersonalFilter;
import com.peoplebase.api.leave.dto.LeaveQueryDtos.PersonalPage;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.time.YearMonth;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class PersonalLeaveController {
    private final PersonalLeaveService service;
    private final LeaveQueryService queries;

    @GetMapping("/api/me/leave")
    public PersonalLeaveService.Overview overview(@RequestParam(required=false) YearMonth month,
            @RequestParam(required=false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate yearStart,
            Authentication actor) {
        return service.read(actor.getName(),month,yearStart);
    }

    @GetMapping("/api/me/leave/requests")
    public PersonalPage requests(@Valid @ModelAttribute PersonalFilter filter, Authentication actor) {
        return queries.personal(filter,actor.getName());
    }

    @GetMapping("/api/me/leave/calendar")
    public PersonalLeaveService.Calendar calendar(@RequestParam(required=false) YearMonth month, Authentication actor) {
        return service.calendar(actor.getName(),month);
    }

    @GetMapping("/api/me/leave/policy")
    public PersonalLeaveService.PolicyWorkspace policy(Authentication actor) {
        return service.policy(actor.getName());
    }

    @GetMapping("/api/me/leave/request-context")
    public PersonalLeaveService.DraftContext draftContext(Authentication actor) {
        return service.draftContext(actor.getName());
    }
}
