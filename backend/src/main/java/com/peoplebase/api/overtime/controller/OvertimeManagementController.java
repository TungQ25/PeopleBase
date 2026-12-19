package com.peoplebase.api.overtime.controller;

import com.peoplebase.api.overtime.dto.OvertimeQueryDtos.*;
import com.peoplebase.api.overtime.service.OvertimeManagementQuery;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/overtime/management")
@RequiredArgsConstructor
public class OvertimeManagementController {
    private final OvertimeManagementQuery queries;

    @GetMapping("/requests")
    public ManagementPage requests(@Valid @ModelAttribute ManagementFilter filter, Authentication actor) {
        return queries.list(filter,false,actor.getName());
    }

    @GetMapping("/approval-queue")
    public ManagementPage queue(@Valid @ModelAttribute ManagementFilter filter, Authentication actor) {
        return queries.list(filter,true,actor.getName());
    }

    @GetMapping("/request-targets")
    public List<EmployeeLabel> targets(@RequestParam(defaultValue="") @Size(max=150) String search, Authentication actor) {
        return queries.targets(search,actor.getName());
    }
}
