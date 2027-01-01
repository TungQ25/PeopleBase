package com.peoplebase.api.performance.controller;

import com.peoplebase.api.performance.dto.KPIBonusRequests.*;
import com.peoplebase.api.performance.service.KPIBonusService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/kpi-bonus")
public class KPIBonusController {
    private final KPIBonusService service;
    @GetMapping("/capabilities") public Object capabilities(Authentication actor){return service.capabilities(actor);}
    @GetMapping("/cycles") public Object cycles(Authentication actor){return service.cycles(actor);}
    @GetMapping("/reviews") public Object reviews(@RequestParam long cycleId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor){return service.reviews(cycleId,page,size,actor);}
    @GetMapping("/reviews/{id}/periods") public Object periods(@PathVariable long id,Authentication actor){return service.periods(id,actor);}
    @PostMapping("/previews") public Object preview(@Valid @RequestBody Preview request,Authentication actor){return service.preview(request,actor);}
    @GetMapping("/proposals") public Object list(@RequestParam(required=false) Long cycleId,@RequestParam(defaultValue="") String status,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor){return service.list(cycleId,status,page,size,actor);}
    @GetMapping("/proposals/{id}") public Object detail(@PathVariable long id,Authentication actor){return service.detail(id,actor);}
    @PostMapping("/proposals") @ResponseStatus(HttpStatus.NO_CONTENT) public void create(@Valid @RequestBody Proposal request,Authentication actor){service.create(request,actor);}
    @PutMapping("/proposals/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void edit(@PathVariable long id,@Valid @RequestBody Proposal request,Authentication actor){service.change(id,request,false,actor);}
    @PostMapping("/proposals/{id}/revisions") @ResponseStatus(HttpStatus.NO_CONTENT) public void revise(@PathVariable long id,@Valid @RequestBody Proposal request,Authentication actor){service.change(id,request,true,actor);}
    @PostMapping("/proposals/{id}/actions") @ResponseStatus(HttpStatus.NO_CONTENT) public void action(@PathVariable long id,@Valid @RequestBody Action request,Authentication actor){service.action(id,request,actor);}
}
