package com.peoplebase.api.attendance.controller;

import com.peoplebase.api.attendance.dto.CycleConfigurationRepairDtos.*;
import com.peoplebase.api.attendance.service.CycleConfigurationRepairService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/attendance/cycle-configuration-repairs")
@RequiredArgsConstructor
public class CycleConfigurationRepairController {
    private final CycleConfigurationRepairService repairs;

    @PostMapping("/preview")
    public RepairPreview preview(@RequestBody @Valid RepairRequest request, Authentication actor) {
        return repairs.preview(request, actor.getName());
    }

    @PostMapping
    public RepairResponse repair(@RequestBody @Valid RepairRequest request, Authentication actor) {
        return repairs.repair(request, actor.getName());
    }
}
