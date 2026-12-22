package com.peoplebase.api.employee.controller;

import com.peoplebase.api.employee.dto.PersonnelChange.*;
import com.peoplebase.api.employee.service.PersonnelChangeDrafts;
import com.peoplebase.api.employee.service.PersonnelChangeQuery;
import com.peoplebase.api.employee.service.PersonnelChangeWorkflow;
import com.peoplebase.api.employee.service.PersonnelChangeApplication;
import com.peoplebase.api.common.exception.ConflictException;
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
    private final PersonnelChangeWorkflow workflow;
    private final PersonnelChangeApplication application;

    @GetMapping("/personnel-changes/{id}/application-status")
    public ApplicationStatus applicationStatus(Authentication actor, @PathVariable long id, @RequestParam long version) {
        return application.status(actor.getName(),id,version);
    }

    @PostMapping("/personnel-changes/{id}/apply")
    public Outcome apply(Authentication actor, @PathVariable long id, @Valid @RequestBody Apply input) {
        return checked(application.apply(actor.getName(),id,input));
    }

    @PostMapping("/personnel-changes/{id}/recover")
    public Outcome recover(Authentication actor, @PathVariable long id, @Valid @RequestBody Recovery input) {
        return application.recover(actor.getName(),id,input);
    }

    @GetMapping("/personnel-changes/my-tasks")
    public Inbox inbox(Authentication actor, @RequestParam(required = false) String search,
                       @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return workflow.inbox(actor.getName(),search,page,size);
    }

    @GetMapping("/personnel-changes/{id}/workflow")
    public Commands commands(Authentication actor, @PathVariable long id, @RequestParam long version) {
        return workflow.commands(actor.getName(),id,version);
    }

    @PostMapping("/personnel-changes/{id}/submit")
    public Outcome submit(Authentication actor, @PathVariable long id, @Valid @RequestBody Submit input) {
        return workflow.submit(actor.getName(),id,input);
    }

    @PostMapping("/personnel-changes/{id}/cancel")
    public Outcome cancel(Authentication actor, @PathVariable long id, @Valid @RequestBody Cancel input) {
        return workflow.cancel(actor.getName(),id,input);
    }

    @PostMapping("/personnel-changes/{id}/approve")
    public Outcome approve(Authentication actor, @PathVariable long id, @Valid @RequestBody Decision input) {
        return checked(workflow.decide(actor.getName(),id,input,true));
    }

    @PostMapping("/personnel-changes/{id}/reject")
    public Outcome reject(Authentication actor, @PathVariable long id, @Valid @RequestBody Decision input) {
        return checked(workflow.decide(actor.getName(),id,input,false));
    }

    private Outcome checked(Outcome outcome) {
        if ("ACCESS_REVOKED".equals(outcome.blocked())) throw com.peoplebase.api.auth.service.AuthorizationService.denied();
        if (outcome.blocked()!=null) throw new ConflictException(outcome.blocked());
        return outcome;
    }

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
