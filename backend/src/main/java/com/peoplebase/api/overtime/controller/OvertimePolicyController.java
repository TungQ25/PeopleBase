package com.peoplebase.api.overtime.controller;

import com.peoplebase.api.overtime.dto.OvertimePolicyDtos.*;
import com.peoplebase.api.overtime.service.OvertimePolicyService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/overtime/policies")
@RequiredArgsConstructor
public class OvertimePolicyController {
    private final OvertimePolicyService service;

    @GetMapping
    public List<Policy> list(@RequestParam(required=false) LocalDate effectiveOn,
                             @RequestParam(required=false) String code, Authentication actor) {
        return service.list(effectiveOn,code,actor.getName());
    }

    @GetMapping("/{id}")
    public Policy detail(@PathVariable long id, Authentication actor) {
        return service.find(id,actor.getName());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Policy publish(@Valid @RequestBody Publish input, Authentication actor) {
        return service.publish(input,actor.getName());
    }

    @PostMapping("/{id}/close")
    public Policy close(@PathVariable long id, @Valid @RequestBody Close input, Authentication actor) {
        return service.close(id,input,actor.getName());
    }
}
