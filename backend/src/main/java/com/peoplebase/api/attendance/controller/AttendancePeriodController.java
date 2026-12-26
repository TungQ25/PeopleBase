package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.AttendancePeriodDtos.*;
import com.peoplebase.api.attendance.entity.AttendancePeriod.State;
import com.peoplebase.api.attendance.service.AttendancePeriodService;
import com.peoplebase.api.attendance.service.AttendancePeriodQueryService;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import com.peoplebase.api.attendance.service.AttendancePeriodReadinessService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/attendance/periods")
@RequiredArgsConstructor
public class AttendancePeriodController {
    private final AttendancePeriodService periods;
    private final AttendancePeriodReadinessService readiness;
    private final AttendancePeriodQueryService queries;

    @GetMapping("/workspace")
    public PeriodWorkspace workspace(@RequestParam(required=false) Long cycleId,@RequestParam(required=false) State state,
            @RequestParam(required=false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required=false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="10") int size,Authentication actor) {
        return queries.workspace(cycleId,state,from,to,page,size,actor.getName());
    }

    @GetMapping("/{id}/workspace")
    public PeriodItem workspacePeriod(@PathVariable long id,Authentication actor) {
        return queries.workspacePeriod(id,actor.getName());
    }

    @GetMapping("/{id}/reconciliation-preview")
    public ReconciliationPreview preview(@PathVariable long id,@RequestParam long expectedVersion,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, Authentication actor) {
        return queries.preview(id,expectedVersion,from,to,actor.getName());
    }

    @GetMapping("/{id}/reconciliation-progress")
    public ResponseEntity<ReconciliationProgress> progress(@PathVariable long id,@RequestParam(required=false) UUID requestKey,Authentication actor) {
        var progress = queries.progress(id,requestKey,actor.getName());
        return progress == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(progress);
    }

    @GetMapping
    public List<PeriodSummary> list(@RequestParam long cycleId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, Authentication actor) {
        return queries.list(cycleId, from, to, actor.getName());
    }

    @GetMapping("/{id}")
    public PeriodSummary detail(@PathVariable long id, Authentication actor) {
        return queries.detail(id, actor.getName());
    }

    @GetMapping("/{id}/history")
    public PeriodHistory history(@PathVariable long id, Authentication actor) {
        return queries.history(id, actor.getName());
    }

    @GetMapping("/{id}/versions/{sequence}/results")
    public PublishedResults results(@PathVariable long id,@PathVariable int sequence,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor) {
        return queries.publishedResults(id,sequence,page,size,actor.getName());
    }

    @GetMapping("/{id}/version-comparison")
    public PublicationComparison compare(@PathVariable long id,@RequestParam int fromVersion,@RequestParam int toVersion,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,Authentication actor) {
        return queries.compare(id,fromVersion,toVersion,page,size,actor.getName());
    }

    @GetMapping("/{id}/finalization-readiness")
    public Readiness readiness(@PathVariable long id, Authentication actor) {
        return readiness.read(id, actor.getName());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Created create(@Valid @RequestBody CreateRequest request, Authentication actor) {
        return periods.create(request, actor.getName());
    }

    @PostMapping("/{id}/review")
    public Reviewed review(@PathVariable long id, @Valid @RequestBody StartReview request, Authentication actor) {
        return periods.review(id, request, actor.getName());
    }

    @PostMapping("/{id}/finalize")
    public Finalized finalizePeriod(@PathVariable long id, @Valid @RequestBody FinalizeRequest request,
                                    Authentication actor) {
        return periods.finalizePeriod(id, request, actor.getName());
    }

    @PostMapping("/{id}/reopen")
    public Reopened reopen(@PathVariable long id, @Valid @RequestBody ReopenRequest request, Authentication actor) {
        return periods.reopen(id, request, actor.getName());
    }
    @PostMapping("/{id}/reconcile")
    public ReconciliationQueued reconcile(@PathVariable long id,@Valid @RequestBody ReconciliationRequest request,Authentication actor) {
        return periods.reconcile(id,request,actor.getName());
    }
}
