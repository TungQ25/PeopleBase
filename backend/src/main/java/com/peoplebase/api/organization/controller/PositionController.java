package com.peoplebase.api.organization.controller;

import com.peoplebase.api.common.web.ActiveStatusRequest;
import com.peoplebase.api.organization.dto.PositionCreateRequest;
import com.peoplebase.api.organization.dto.PositionResponse;
import com.peoplebase.api.organization.dto.PositionUpdateRequest;
import com.peoplebase.api.organization.service.PositionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/positions")
@RequiredArgsConstructor
public class PositionController {

    private final PositionService positionService;

    @GetMapping
    public List<PositionResponse> getAll(@RequestParam(required = false) Boolean active, Authentication actor) {
        return positionService.getAll(active, actor.getName());
    }

    @GetMapping("/{id}")
    public PositionResponse getById(@PathVariable Long id, Authentication actor) {
        return positionService.getById(id, actor.getName());
    }

    @PostMapping
    public ResponseEntity<PositionResponse> create(@Valid @RequestBody PositionCreateRequest request, Authentication actor) {
        return ResponseEntity.status(HttpStatus.CREATED).body(positionService.create(request, actor.getName()));
    }

    @PutMapping("/{id}")
    public PositionResponse update(@PathVariable Long id, @Valid @RequestBody PositionUpdateRequest request, Authentication actor,
                                   @RequestHeader(value = "If-Match", required = false) String revision) {
        return positionService.update(id, request, actor.getName(), revision);
    }

    @PatchMapping("/{id}/status")
    public PositionResponse updateStatus(@PathVariable Long id, @Valid @RequestBody ActiveStatusRequest request, Authentication actor,
                                         @RequestHeader(value = "If-Match", required = false) String revision) {
        return positionService.updateStatus(id, request.active(), actor.getName(), revision);
    }
}
