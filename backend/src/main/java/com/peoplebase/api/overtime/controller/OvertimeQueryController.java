package com.peoplebase.api.overtime.controller;

import com.peoplebase.api.overtime.dto.OvertimeQueryDtos.*;
import com.peoplebase.api.overtime.service.OvertimeQueryService;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/overtime/employees/{employeeId}/requests")
public class OvertimeQueryController {
    private final OvertimeQueryService queries;

    @GetMapping
    public Page list(@PathVariable long employeeId,
            @RequestParam(required=false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required=false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required=false) Status status,
                     @RequestParam(required=false) Long beforeId, @RequestParam(defaultValue="20") int limit,
                     Authentication actor) {
        return queries.list(employeeId,from,to,status,beforeId,limit,actor.getName());
    }

    @GetMapping("/{id}")
    public Request request(@PathVariable long employeeId, @PathVariable long id, Authentication actor) {
        return queries.request(employeeId,id,actor.getName());
    }

    @GetMapping("/{id}/history")
    public History history(@PathVariable long employeeId, @PathVariable long id, Authentication actor) {
        return queries.history(employeeId,id,actor.getName());
    }
}
