package com.peoplebase.api.leave.controller;

import com.peoplebase.api.leave.service.PersonalLeaveService;
import java.time.YearMonth;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class PersonalLeaveController {
    private final PersonalLeaveService service;

    @GetMapping("/api/me/leave")
    public PersonalLeaveService.Overview overview(@RequestParam(required=false) YearMonth month, Authentication actor) {
        return service.read(actor.getName(),month);
    }
}
