package com.peoplebase.api.employee.controller;

import com.peoplebase.api.employee.dto.Resignation.*;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.service.ResignationQuery;
import com.peoplebase.api.workflow.enums.WorkflowRequestStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.employee.dto.PersonnelChange.Outcome;
import com.peoplebase.api.employee.service.ResignationWorkflow;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import java.time.LocalDate;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ResignationController {
    private static final String BASE="/resignation-requests";
    private final ResignationQuery query;
    private final ResignationWorkflow workflow;

    @GetMapping({BASE,BASE+"/{personal:me}"})
    public Directory directory(Authentication actor,@PathVariable(required=false) String personal,
            @RequestParam(required=false) String search,@RequestParam(required=false) WorkflowRequestStatus status,
            @RequestParam(required=false) String phase,@RequestParam(required=false) LocalDate from,
            @RequestParam(required=false) LocalDate to,@RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="20") int size,@RequestParam(required=false) String department,
            @RequestParam(required=false) EmployeeStatus employeeStatus) {
        return query.directory(actor.getName(),new Filter(search,status,phase,from,to,page,size,department,employeeStatus),personal!=null);
    }

    @GetMapping(BASE+"/{id:[0-9]+}")
    public Detail detail(Authentication actor,@PathVariable long id) {
        return query.detail(actor.getName(),id);
    }

    @GetMapping(BASE+"/me/{id:[0-9]+}")
    public Detail personalDetail(Authentication actor,@PathVariable long id) {
        return query.detail(actor.getName(),id,true);
    }

    @GetMapping(BASE+"/{id}/history")
    public History history(Authentication actor,@PathVariable long id) {
        return query.detail(actor.getName(),id).history();
    }

    @GetMapping(BASE+"/{id}/completion-status")
    public Completion completion(Authentication actor,@PathVariable long id) {
        return query.detail(actor.getName(),id).completion();
    }
    @GetMapping(BASE+"/{id}/exceptions")
    public Sources exceptions(Authentication actor,@PathVariable long id) {
        return workflow.exceptions(actor.getName(),id);
    }

    @GetMapping(BASE+"/my-tasks")
    public Inbox inbox(Authentication actor,@RequestParam(defaultValue="") String search,
                       @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return workflow.inbox(actor.getName(),search,page,size);
    }

    @GetMapping(BASE+"/candidates")
    public CandidatePage candidates(Authentication actor,@RequestParam(defaultValue="") String search) {
        return workflow.candidates(actor.getName(),search);
    }

    @GetMapping(BASE+"/{id}/actions")
    public Availability actions(Authentication actor,@PathVariable long id,@RequestParam long version) {
        return workflow.actions(actor.getName(),id,version);
    }

    @PostMapping(BASE)
    @ResponseStatus(HttpStatus.CREATED)
    public Outcome create(Authentication actor,@Valid @RequestBody Draft draft) {
        return workflow.save(actor.getName(),null,draft);
    }

    @PatchMapping(BASE+"/{id}")
    public Outcome edit(Authentication actor,@PathVariable long id,@Valid @RequestBody Draft draft) {
        return workflow.save(actor.getName(),id,draft);
    }

    @PostMapping(BASE+"/{id}/{action:submit|cancel|approve|reject|reroute|apply|retry|reconcile|record-issue}")
    public Outcome command(Authentication actor,@PathVariable long id,@PathVariable String action,
                           @Valid @RequestBody Command command) {
        var result=workflow.command(actor.getName(),id,action,command);
        if (result.blocked()!=null) throw new ConflictException(result.blocked());
        return result;
    }
}
