package com.peoplebase.api.overtime.controller;

import com.peoplebase.api.overtime.dto.OvertimeQueryDtos.*;
import com.peoplebase.api.overtime.dto.OvertimeRequestDtos.EditorDay;
import com.peoplebase.api.overtime.service.OvertimeQueryService;
import com.peoplebase.api.overtime.service.OvertimeRequestService;
import java.time.*;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/me/overtime")
public class PersonalOvertimeController {
    private final OvertimeQueryService queries;
    private final OvertimeRequestService requests;

    @GetMapping
    public PersonalOverview overview(@RequestParam(required=false) YearMonth month, Authentication actor) {
        return queries.personalOverview(month,actor.getName());
    }

    @GetMapping("/requests")
    public Page list(@RequestParam(required=false) YearMonth month, @RequestParam(required=false) Status status,
                     @RequestParam(required=false) Long beforeId, @RequestParam(defaultValue="20") int limit, Authentication actor) {
        return queries.personalList(month,status,beforeId,limit,actor.getName());
    }

    @GetMapping("/editor-context")
    public List<EditorDay> editorContext(@RequestParam("date") @DateTimeFormat(iso=DateTimeFormat.ISO.DATE)
                                         List<LocalDate> dates, Authentication actor) {
        return requests.personalEditorContext(dates,actor.getName());
    }
}
