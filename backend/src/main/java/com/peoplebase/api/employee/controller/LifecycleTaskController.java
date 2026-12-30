package com.peoplebase.api.employee.controller;

import com.peoplebase.api.employee.dto.LifecycleTasks.*;
import com.peoplebase.api.employee.service.LifecycleTaskService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class LifecycleTaskController {
    private final LifecycleTaskService tasks;
    @GetMapping("/lifecycle-cases")
    public CaseOptions cases(Authentication actor,@RequestParam long employeeId,@RequestParam Kind kind,
                             @RequestParam(required=false) Long resignationId) {
        return tasks.cases(actor,employeeId,kind,resignationId);
    }
    @GetMapping("/lifecycle-cases/{id}")
    public CaseView detail(Authentication actor,@PathVariable long id) { return tasks.detail(actor,id); }
    @PostMapping("/lifecycle-cases") @ResponseStatus(HttpStatus.CREATED)
    public Receipt create(Authentication actor,@Valid @RequestBody CreateCase input) { return tasks.createCase(actor,input); }
    @PostMapping("/lifecycle-cases/{id}/tasks") @ResponseStatus(HttpStatus.CREATED)
    public Receipt createTask(Authentication actor,@PathVariable long id,@Valid @RequestBody SaveTask input) {
        return tasks.saveTask(actor,id,null,input);
    }
    @PutMapping("/lifecycle-cases/{caseId}/tasks/{id}")
    public Receipt editTask(Authentication actor,@PathVariable long caseId,@PathVariable long id,@Valid @RequestBody SaveTask input) {
        return tasks.saveTask(actor,caseId,id,input);
    }
    @GetMapping("/lifecycle-cases/{id}/assignees")
    public List<Assignee> assignees(Authentication actor,@PathVariable long id,@RequestParam(defaultValue="") String search) {
        return tasks.assignees(actor,id,search);
    }
    @PostMapping("/lifecycle-cases/{id}/complete")
    public Receipt completeCase(Authentication actor,@PathVariable long id,@Valid @RequestBody Command input) {
        return tasks.completeCase(actor,id,input);
    }
    @GetMapping({"/lifecycle-tasks","/lifecycle-tasks/{mode:me}"})
    public Page list(Authentication actor,@PathVariable(required=false) String mode,
                     @RequestParam(defaultValue="") String search,@RequestParam(required=false) State status,
                     @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return tasks.tasks(actor,mode!=null,search,status,page,size);
    }
    @GetMapping({"/lifecycle-tasks/{id:[0-9]+}","/lifecycle-tasks/me/{id:[0-9]+}"})
    public TaskDetail task(Authentication actor,@PathVariable long id,jakarta.servlet.http.HttpServletRequest request) {
        return tasks.task(actor,id,request.getRequestURI().contains("/lifecycle-tasks/me/"));
    }
    @GetMapping({"/lifecycle-tasks/{id}/history","/lifecycle-tasks/me/{id}/history"})
    public List<EventView> history(Authentication actor,@PathVariable long id,jakarta.servlet.http.HttpServletRequest request) {
        return tasks.task(actor,id,request.getRequestURI().contains("/lifecycle-tasks/me/")).history();
    }
    @GetMapping({"/lifecycle-tasks/{id}/actions","/lifecycle-tasks/me/{id}/actions"})
    public List<String> actions(Authentication actor,@PathVariable long id,jakarta.servlet.http.HttpServletRequest request) {
        return tasks.task(actor,id,request.getRequestURI().contains("/lifecycle-tasks/me/")).task().actions();
    }
    @PostMapping("/lifecycle-tasks/{id}/{action:start|progress|complete|verify|waive|cancel|assign}")
    public Receipt command(Authentication actor,@PathVariable long id,@PathVariable String action,@Valid @RequestBody Command input) {
        return tasks.command(actor,id,action,input);
    }
}
