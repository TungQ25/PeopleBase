package com.peoplebase.api.performance.controller;

import com.peoplebase.api.performance.dto.KPIFoundationRequests.*;
import com.peoplebase.api.performance.enums.*;
import com.peoplebase.api.performance.service.*;
import jakarta.validation.Valid;
import java.util.*;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api")
public class KPIFoundationController {
    private final KPIFoundationService service;
    @GetMapping("/kpi-cycles")
    public Object cycles(@RequestParam(required=false) Integer year,@RequestParam(required=false) Integer month,
            @RequestParam(required=false) PerformanceCycleStatus status,@RequestParam(defaultValue="") String search,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor) {
        return service.cycleList(year,month,status,search,page,size,actor);
    }
    @GetMapping("/kpi-cycles/{id}") public Object cycle(@PathVariable long id,Authentication actor){return service.cycleDetail(id,actor);}
    @PostMapping("/kpi-cycles") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void createCycle(@Valid @RequestBody Cycle body,Authentication actor){service.saveCycle(null,body,actor);}
    @PutMapping("/kpi-cycles/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void saveCycle(@PathVariable long id,@Valid @RequestBody Cycle body,Authentication actor){service.saveCycle(id,body,actor);}
    @PostMapping("/kpi-cycles/{id}/transitions") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void transition(@PathVariable long id,@Valid @RequestBody Transition body,Authentication actor){service.transition(id,body,actor);}
    @GetMapping("/kpi-definitions")
    public Object definitions(@RequestParam(defaultValue="") String search,@RequestParam(required=false) KPIDefinitionStatus status,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor){return service.definitionList(search,status,page,size,actor);}
    @GetMapping("/kpi-definitions/{id}") public Object definition(@PathVariable long id,Authentication actor){return service.definitionDetail(id,actor);}
    @PostMapping("/kpi-definitions") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void createDefinition(@Valid @RequestBody Definition body,Authentication actor){service.saveDefinition(null,body,actor);}
    @PostMapping("/kpi-definitions/{id}/revisions") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reviseDefinition(@PathVariable long id,@Valid @RequestBody Definition body,Authentication actor){service.saveDefinition(id,body,actor);}
    @GetMapping("/kpi-policies") public Object policies(Authentication actor){return service.policies(actor);}
    @PostMapping("/kpi-policies/preview") public Object preview(@Valid @RequestBody Preview body,Authentication actor){return service.preview(body,actor);}
    @PostMapping("/kpi-policies/{kind}/{id}/revisions") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revisePolicy(@PathVariable String kind,@PathVariable long id,@Valid @RequestBody PolicyRevision body,Authentication actor){service.revisePolicy(kind,id,body,actor);}
    @GetMapping("/kpi-foundation/history/{type}/{id}") public Object history(@PathVariable String type,@PathVariable long id,Authentication actor){return service.history(type,id,actor);}
}
