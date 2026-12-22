package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.CycleCoverageDtos.*;
import com.peoplebase.api.attendance.service.CycleCoverageService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/attendance/cycle-coverages")
@RequiredArgsConstructor
public class CycleCoverageController {
    private final CycleCoverageService coverage;

    @PostMapping("/preview")
    public CoveragePreview preview(
            @RequestBody @Valid CoverageRequest request, Authentication actor) {
        return coverage.preview(request, actor.getName());
    }

    @PostMapping
    public CoverageResponse configure(
            @RequestBody @Valid CoverageRequest request, Authentication actor) {
        return coverage.configure(request, actor.getName());
    }
}
