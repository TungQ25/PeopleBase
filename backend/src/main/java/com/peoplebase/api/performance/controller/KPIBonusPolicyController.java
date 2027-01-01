package com.peoplebase.api.performance.controller;

import com.peoplebase.api.performance.dto.KPIBonusRequests.*;
import com.peoplebase.api.performance.service.KPIBonusPolicyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/kpi-bonus")
@RequiredArgsConstructor
public class KPIBonusPolicyController {
    private final KPIBonusPolicyService service;
    @GetMapping("/policies") public Object published(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor){return service.list(false,page,size,actor);}
    @GetMapping("/policies/{id}") public Object published(@PathVariable long id,Authentication actor){return service.detail(id,false,actor);}
    @GetMapping("/rating-policies") public Object ratings(Authentication actor){return service.ratingPolicies(actor);}
    @GetMapping("/policy-drafts") public Object drafts(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor){return service.list(true,page,size,actor);}
    @GetMapping("/policy-drafts/{id}") public Object draft(@PathVariable long id,Authentication actor){return service.detail(id,true,actor);}
    @PostMapping("/policy-drafts") @ResponseStatus(HttpStatus.NO_CONTENT) public void create(@Valid @RequestBody PolicyDraft body,Authentication actor){service.create(body,actor);}
    @PutMapping("/policy-drafts/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void edit(@PathVariable long id,@Valid @RequestBody PolicyDraft body,Authentication actor){service.edit(id,body,actor);}
    @PostMapping("/policy-drafts/{id}/actions") @ResponseStatus(HttpStatus.NO_CONTENT) public void activate(@PathVariable long id,@Valid @RequestBody Action body,Authentication actor){service.activate(id,body,actor);}
}
