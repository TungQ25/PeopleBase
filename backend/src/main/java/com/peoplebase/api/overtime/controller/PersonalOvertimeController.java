package com.peoplebase.api.overtime.controller;

import com.peoplebase.api.overtime.dto.OvertimeQueryDtos.*;
import com.peoplebase.api.overtime.service.OvertimeQueryService;
import java.time.YearMonth;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/me/overtime")
public class PersonalOvertimeController {
    private final OvertimeQueryService queries;

    @GetMapping
    public PersonalOverview overview(@RequestParam(required=false) YearMonth month, Authentication actor) {
        return queries.personalOverview(month,actor.getName());
    }

    @GetMapping("/requests")
    public Page list(@RequestParam(required=false) YearMonth month, @RequestParam(required=false) Status status,
                     @RequestParam(required=false) Long beforeId, @RequestParam(defaultValue="20") int limit, Authentication actor) {
        return queries.personalList(month,status,beforeId,limit,actor.getName());
    }
}
