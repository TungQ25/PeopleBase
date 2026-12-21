package com.peoplebase.api.employee.controller;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.employee.dto.PersonnelChange.Outcome;
import com.peoplebase.api.employee.dto.TemporaryInactive.*;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.service.TemporaryInactiveQuery;
import com.peoplebase.api.employee.service.TemporaryInactiveWorkflow;
import com.peoplebase.api.workflow.enums.WorkflowRequestStatus;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class TemporaryInactiveController {
    private static final String BASE="/temporary-inactive-requests";
    private final TemporaryInactiveQuery query;
    private final TemporaryInactiveWorkflow workflow;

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

    @GetMapping(BASE+"/{id}/history")
    public History history(Authentication actor,@PathVariable long id) {
        return query.detail(actor.getName(),id).history();
    }

    @GetMapping("/employees/{id}/temporary-inactive-periods")
    public List<Period> periods(Authentication actor,@PathVariable long id) {
        return query.periods(actor.getName(),id);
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

    @PostMapping(BASE+"/{id}/{action:submit|cancel|approve|reject|reroute|apply|return|early-return|recover|record-issue}")
    public Outcome command(Authentication actor,@PathVariable long id,@PathVariable String action,
                           @Valid @RequestBody Command command) {
        var result=workflow.command(actor.getName(),id,action,command);
        if (result.blocked()!=null) throw new ConflictException(result.blocked());
        return result;
    }
}
