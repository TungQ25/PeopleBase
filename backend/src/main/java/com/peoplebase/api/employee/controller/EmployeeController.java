package com.peoplebase.api.employee.controller;

import com.peoplebase.api.common.web.ApiError;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.PositiveOrZero;
import com.peoplebase.api.employee.dto.*;
import com.peoplebase.api.employee.enums.EmployeeStatus;
import com.peoplebase.api.employee.service.EmployeeService;
import com.peoplebase.api.employee.service.EmployeeDirectory;
import com.peoplebase.api.organization.enums.ManagementLevel;
import org.springframework.http.ResponseEntity;
import com.peoplebase.api.organization.service.EmployeeAssignmentService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.List;

@RestController
@RequestMapping("/api/employees")
@RequiredArgsConstructor
public class EmployeeController {

    private final EmployeeService employees;
    private final EmployeeAssignmentService assignments;

    @GetMapping
    public EmployeeDirectory.DirectoryPage getAll(@RequestParam(required = false) @Positive Long departmentId,
            @RequestParam(required = false) @Positive Long teamId,
            @RequestParam(required = false) EmployeeStatus status,
            @RequestParam(required = false) @Size(max = 50) String employeeTypeCode,
            @RequestParam(required = false) ManagementLevel managementLevel,
            @RequestParam(required = false) @Size(max = 150) String search,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size, Authentication actor) {
        return employees.getAll(new EmployeeDirectory.Filters(departmentId, teamId, status,
                employeeTypeCode, managementLevel, search), page, size, actor);
    }

    @ExceptionHandler(EmployeeService.DuplicateIdentity.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ApiError duplicateIdentity(EmployeeService.DuplicateIdentity error, HttpServletRequest request) {
        return new ApiError(LocalDateTime.now(), 409, HttpStatus.CONFLICT.name(), error.getMessage(),
                request.getRequestURI(), Map.of("cccdNumber", error.getMessage()));
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiError invalidParameters(HttpServletRequest request) {
        return new ApiError(LocalDateTime.now(), 400, HttpStatus.BAD_REQUEST.name(),
                "Bộ lọc hoặc tham số phân trang không hợp lệ.", request.getRequestURI(), Map.of());
    }

    // An IDENTITY history insert can fail inside EntityManager.persist, before repository translation.
    @ExceptionHandler(org.hibernate.exception.ConstraintViolationException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ApiError writeConflict(HttpServletRequest request) {
        return new ApiError(LocalDateTime.now(), 409, HttpStatus.CONFLICT.name(),
                "Không thể lưu thay đổi do xung đột dữ liệu.", request.getRequestURI(), Map.of());
    }

    @GetMapping("/types")
    public List<EmployeeService.TypeOption> getTypes(Authentication actor) {
        return employees.getTypes(actor);
    }

    @GetMapping("/teams")
    public List<EmployeeAssignmentService.TeamOption> getTeams(@RequestParam @Positive Long departmentId, Authentication actor) {
        return assignments.listTeams(departmentId, actor.getName());
    }

    @GetMapping("/me")
    public EmployeeResponse getMe(Authentication actor) {
        return employees.getMe(actor);
    }

    @PutMapping("/me")
    public ResponseEntity<EmployeeResponse> updateMe(@Valid @RequestBody EmployeeSelfUpdateRequest request, Authentication actor) {
        var result = employees.updateMe(request, actor);
        return result == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(result);
    }

    @GetMapping("/{id}")
    public EmployeeResponse getById(@PathVariable Long id, Authentication actor) {
        return employees.getById(id, actor);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public EmployeeCreationResponse create(@Valid @RequestBody EmployeeCreateRequest request, Authentication actor) {
        return employees.create(request, actor);
    }

    @PutMapping("/{id}")
    public ResponseEntity<EmployeeResponse> update(@PathVariable Long id,
            @Valid @RequestBody EmployeeUpdateRequest request, Authentication actor) {
        var result = employees.update(id, request, actor);
        return result == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(result);
    }

    @PostMapping("/{id}/confirm-join")
    public EmployeeResponse confirmJoin(@PathVariable Long id, @Valid @RequestBody ConfirmJoin request,
                                        Authentication actor) {
        return employees.confirmJoin(id, request.actualJoinDate(), request.reason(), request.evidenceAssetId(), request.version(), actor);
    }

    @PostMapping("/{id}/account")
    public EmployeeCreationResponse provision(@PathVariable Long id, Authentication actor) {
        return employees.retryProvision(id, actor);
    }

    @PostMapping("/{id}/cancel-onboarding")
    public EmployeeResponse cancelOnboarding(@PathVariable Long id, @Valid @RequestBody CancelOnboarding request,
                                              Authentication actor) {
        return employees.cancelOnboarding(id, request.reason(), request.evidenceAssetId(), request.version(), actor);
    }

    public record ConfirmJoin(@NotNull LocalDate actualJoinDate, @Size(max = 2000) String reason,
                              @Positive Long evidenceAssetId, @PositiveOrZero Long version) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không thuộc lệnh tiếp nhận.");
        }
    }

    public record CancelOnboarding(@NotBlank @Size(max = 2000) String reason,
                                  @NotNull @Positive Long evidenceAssetId, @PositiveOrZero Long version) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Trường không thuộc lệnh tiếp nhận.");
        }
    }
}
