package com.peoplebase.api.organization.controller;

import com.peoplebase.api.organization.dto.SettingsCommands.*;
import com.peoplebase.api.organization.service.OrganizationSettingsService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/organization/settings")
@RequiredArgsConstructor
public class OrganizationSettingsController {
    private final OrganizationSettingsService settings;

    @GetMapping
    public Revision current(Authentication actor) {
        return settings.effective(actor.getName(), null);
    }

    @GetMapping("/effective")
    public Revision effective(Authentication actor, @RequestParam LocalDate date) {
        return settings.effective(actor.getName(), date);
    }

    @GetMapping("/revisions")
    public Directory revisions(Authentication actor) {
        return settings.directory(actor.getName());
    }

    @GetMapping("/revisions/{revision}")
    public Revision revision(Authentication actor, @PathVariable int revision) {
        return settings.revision(actor.getName(), revision);
    }

    @PostMapping("/revisions")
    @ResponseStatus(HttpStatus.CREATED)
    public Directory create(Authentication actor, @RequestHeader(value = "If-Match", required = false) String token,
                            @Valid @RequestBody Draft draft) {
        return settings.create(actor.getName(), token, draft);
    }

    @PutMapping("/revisions/{revision}")
    public Directory update(Authentication actor, @RequestHeader(value = "If-Match", required = false) String token,
                            @PathVariable int revision, @Valid @RequestBody Draft draft) {
        return settings.update(actor.getName(), token, revision, draft);
    }

    @PostMapping("/revisions/{revision}/approve")
    public Directory approve(Authentication actor, @RequestHeader(value = "If-Match", required = false) String token,
                             @PathVariable int revision, @Valid @RequestBody Approval approval) {
        return settings.approve(actor.getName(), token, revision, approval);
    }

    @PostMapping("/revisions/{revision}/successor")
    @ResponseStatus(HttpStatus.CREATED)
    public Directory successor(Authentication actor, @RequestHeader(value = "If-Match", required = false) String token,
                               @PathVariable int revision, @Valid @RequestBody Successor request) {
        return settings.successor(actor.getName(), token, revision, request);
    }
}
