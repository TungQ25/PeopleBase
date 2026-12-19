package com.peoplebase.api.overtime.controller;

import com.peoplebase.api.overtime.dto.OvertimeQueryDtos.*;
import com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos.QueueFilter;
import com.peoplebase.api.overtime.dto.OvertimeConfirmationDtos.QueuePage;
import com.peoplebase.api.overtime.service.OvertimeActualQuery;
import com.peoplebase.api.overtime.service.OvertimeIssueQuery;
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
    private final OvertimeActualQuery actual;
    private final OvertimeIssueQuery issues;

    @GetMapping("/issues")
    public ManagementIssues issues(@Valid @ModelAttribute IssueFilter filter, Authentication actor) {
        return issues.list(filter,actor.getName());
    }

    @GetMapping("/confirmation-queue")
    public QueuePage confirmationQueue(@Valid @ModelAttribute QueueFilter filter, Authentication actor) {
        return actual.queue(filter,actor.getName());
    }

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
