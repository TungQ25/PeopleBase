package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.PayrollPeriodDtos.*;
import com.peoplebase.api.payroll.service.PayrollPeriodService;
import com.peoplebase.api.payroll.service.PayrollInputLockService;
import com.peoplebase.api.payroll.service.PayrollSnapshotQueryService;
import com.peoplebase.api.payroll.dto.PayrollSnapshotDtos;
import com.peoplebase.api.payroll.service.PayrollInputLockFoundation.Action;
import com.peoplebase.api.payroll.dto.PayrollInputLockDtos.*;
import com.peoplebase.api.payroll.dto.PayrollReadiness;
import com.peoplebase.api.payroll.service.PayrollReadinessService;
import com.peoplebase.api.payroll.service.PayrollPeriodQueryService;
import com.peoplebase.api.payroll.enums.PayrollPeriodStatus;
import java.time.LocalDate;
import java.util.List;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/periods")
@RequiredArgsConstructor
public class PayrollPeriodController {
    private final PayrollPeriodService periods;
    private final PayrollReadinessService readiness;
    private final PayrollPeriodQueryService queries;
    private final PayrollInputLockService inputLocks;
    private final PayrollSnapshotQueryService snapshots;

    @GetMapping("/{id}/snapshots")
    public PayrollSnapshotDtos.History snapshots(@PathVariable long id,
            @RequestParam(required = false) Integer beforeVersion,
            @RequestParam(defaultValue = "20") int limit, Authentication actor) {
        return snapshots.history(id, beforeVersion, limit, actor.getName());
    }

    @GetMapping("/{id}/snapshots/{version}")
    public PayrollSnapshotDtos.Detail snapshot(@PathVariable long id, @PathVariable int version,
                                                Authentication actor) {
        return snapshots.detail(id, version, actor.getName());
    }

    @PostMapping("/{id}/input-lock")
    public Receipt lock(@PathVariable long id, @Valid @RequestBody Change request, Authentication actor) {
        return inputLocks.change(id, Action.LOCK, request, actor.getName());
    }

    @PostMapping("/{id}/input-unlock")
    public Receipt unlock(@PathVariable long id, @Valid @RequestBody Change request, Authentication actor) {
        return inputLocks.change(id, Action.UNLOCK, request, actor.getName());
    }

    @GetMapping
    public List<Summary> list(@RequestParam(required = false) String planCode,
                              @RequestParam(required = false) PayrollPeriodStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            Authentication actor) {
        return queries.list(planCode, status, from, to, actor.getName());
    }

    @GetMapping("/{id}")
    public Detail detail(@PathVariable long id, Authentication actor) {
        return queries.detail(id, actor.getName());
    }

    @GetMapping("/{id}/history")
    public History history(@PathVariable long id, Authentication actor) {
        return queries.history(id, actor.getName());
    }

    @GetMapping("/{id}/source-readiness")
    public PayrollReadiness readiness(@PathVariable long id, Authentication actor) {
        return readiness.read(id, actor.getName());
    }

    @GetMapping("/{id}/metadata")
    public Metadata metadata(@PathVariable long id, Authentication actor) {
        return periods.metadata(id, actor.getName());
    }

    @PutMapping("/{id}/metadata")
    public Metadata updateMetadata(@PathVariable long id, @Valid @RequestBody UpdateMetadata request,
                                   Authentication actor) {
        return periods.updateMetadata(id, request, actor.getName());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Created create(@Valid @RequestBody Create request, Authentication actor) {
        return periods.create(request, actor.getName());
    }
}
