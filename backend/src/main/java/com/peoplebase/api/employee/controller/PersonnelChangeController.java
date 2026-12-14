package com.peoplebase.api.employee.controller;

import com.peoplebase.api.employee.dto.PersonnelChange.*;
import com.peoplebase.api.employee.service.PersonnelChangeDrafts;
import com.peoplebase.api.employee.service.PersonnelChangeQuery;
import com.peoplebase.api.workflow.enums.WorkflowRequestStatus;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class PersonnelChangeController {
    private final PersonnelChangeQuery query;
    private final PersonnelChangeDrafts drafts;

    @GetMapping("/personnel-changes")
    public Directory directory(Authentication actor, @RequestParam(required = false) String search,
                               @RequestParam(required = false) String kind, @RequestParam(required = false) WorkflowRequestStatus status,
                               @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
                               @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return query.directory(actor.getName(),new Filter(search,kind,status,from,to,page,size));
    }

    @GetMapping("/personnel-changes/{id}")
    public Detail detail(Authentication actor, @PathVariable long id) {
        return query.detail(actor.getName(),id);
    }

    @GetMapping("/employees/{id}/assignment-history")
    public History history(Authentication actor, @PathVariable long id) {
        return query.history(actor.getName(),id);
    }

    @GetMapping("/personnel-changes/options")
    public Options options(Authentication actor, @RequestParam(required = false) Long requestId,
                           @RequestParam(required = false) String search, @RequestParam(defaultValue = "0") int page) {
        return drafts.options(actor.getName(),requestId,search,page);
    }

    @PostMapping("/personnel-changes")
    @ResponseStatus(HttpStatus.CREATED)
    public Detail create(Authentication actor, @Valid @RequestBody Draft draft) {
        return drafts.save(actor.getName(),null,draft);
    }

    @PatchMapping("/personnel-changes/{id}")
    public Detail edit(Authentication actor, @PathVariable long id, @Valid @RequestBody Draft draft) {
        return drafts.save(actor.getName(),id,draft);
    }
}
