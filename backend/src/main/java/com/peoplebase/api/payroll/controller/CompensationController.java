package com.peoplebase.api.payroll.controller;

import com.peoplebase.api.payroll.dto.CompensationDtos.*;
import com.peoplebase.api.payroll.service.CompensationService;
import com.peoplebase.api.payroll.service.CompensationQueryService;
import com.peoplebase.api.payroll.service.SalarySegmentPreviewService;
import com.peoplebase.api.payroll.service.AllowancePreviewService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payroll/compensation")
@RequiredArgsConstructor
public class CompensationController {
    private final CompensationService compensation;
    private final CompensationQueryService queries;
    private final SalarySegmentPreviewService salaryPreview;
    private final AllowancePreviewService allowancePreview;

    @GetMapping("/allowance-preview")
    public AllowancePreview allowancePreview(@RequestParam long employeeId, @RequestParam long periodId,
                                             @RequestParam AllowanceCode componentCode, Authentication actor) {
        return allowancePreview.preview(actor.getName(), periodId, employeeId, componentCode);
    }

    @GetMapping("/salary-preview")
    public SalarySegmentPreview salaryPreview(@RequestParam long employeeId, @RequestParam long periodId,
                                              Authentication actor) {
        return salaryPreview.preview(actor.getName(), periodId, employeeId);
    }

    @GetMapping("/assignments")
    public List<Assignment> list(@RequestParam long employeeId, @RequestParam(required = false) String componentCode,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate effectiveOn,
            Authentication actor) {
        return queries.list(employeeId, componentCode, effectiveOn, actor.getName());
    }

    @GetMapping("/workspace")
    public Workspace workspace(@Valid @ModelAttribute WorkspaceFilter filter,Authentication actor) {
        return queries.workspace(filter,actor.getName());
    }

    @GetMapping("/workspace/{id}")
    public AssignmentDetail detail(@PathVariable long id,@RequestParam long employeeId,Authentication actor) {
        return queries.detail(employeeId,id,actor.getName());
    }

    @GetMapping("/assignments/{id}/history")
    public History history(@PathVariable long id, @RequestParam long employeeId, Authentication actor) {
        return queries.history(employeeId, id, actor.getName());
    }

    @PostMapping("/base-salaries")
    @ResponseStatus(HttpStatus.CREATED)
    public Assigned assignBaseSalary(@Valid @RequestBody Assign input, Authentication actor) {
        return compensation.assignBaseSalary(input, actor.getName());
    }

    @PostMapping("/allowances/{code}")
    @ResponseStatus(HttpStatus.CREATED)
    public Assigned assignAllowance(@PathVariable AllowanceCode code, @Valid @RequestBody Assign input,
                                    Authentication actor) {
        return compensation.assignAllowance(code, input, actor.getName());
    }

    @PostMapping("/assignments/{id}/end")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void end(@PathVariable long id, @Valid @RequestBody End input, Authentication actor) {
        compensation.end(id, input, actor.getName());
    }

    @PostMapping("/assignments/{id}/revisions")
    @ResponseStatus(HttpStatus.CREATED)
    public Assigned revise(@PathVariable long id, @Valid @RequestBody Revise input, Authentication actor) {
        return compensation.revise(id, input, actor.getName());
    }
}
