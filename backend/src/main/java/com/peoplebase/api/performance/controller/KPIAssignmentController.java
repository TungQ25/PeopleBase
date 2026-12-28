package com.peoplebase.api.performance.controller;

import com.peoplebase.api.performance.dto.KPIAssignmentRequests.*;
import com.peoplebase.api.performance.service.KPIAssignmentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/kpi-assignments")
public class KPIAssignmentController {
    private final KPIAssignmentService service;
    @GetMapping public Object list(@RequestParam long cycleId,@RequestParam(required=false) Long employeeId,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor){return service.list(cycleId,employeeId,page,size,actor);}
    @GetMapping("/choices") public Object choices(@RequestParam(required=false) Long employeeId,@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="0") int page,Authentication actor){return service.choices(employeeId,search,page,actor);}
    @GetMapping("/{id}") public Object get(@PathVariable long id,Authentication actor){return service.detail(id,actor);}
    @GetMapping("/{id}/history") public Object history(@PathVariable long id,Authentication actor){return service.history(id,actor);}
    @PostMapping @ResponseStatus(HttpStatus.NO_CONTENT) public void create(@Valid @RequestBody Draft body,Authentication actor){service.create(body,actor);}
    @PostMapping("/{id}/revisions") @ResponseStatus(HttpStatus.NO_CONTENT) public void revise(@PathVariable long id,@Valid @RequestBody Revision body,Authentication actor){service.revise(id,body,actor);}
    @PostMapping("/{id}/transitions") @ResponseStatus(HttpStatus.NO_CONTENT) public void transition(@PathVariable long id,@Valid @RequestBody Transition body,Authentication actor){service.transition(id,body,actor);}
    @PostMapping("/{id}/progress") @ResponseStatus(HttpStatus.NO_CONTENT) public void progress(@PathVariable long id,@Valid @RequestBody Progress body,Authentication actor){service.report(id,body,actor);}
}
