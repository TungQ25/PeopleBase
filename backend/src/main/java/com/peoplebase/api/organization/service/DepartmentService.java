package com.peoplebase.api.organization.service;

import com.peoplebase.api.common.exception.DuplicateResourceException;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.common.util.TextNormalizer;
import com.peoplebase.api.organization.dto.DepartmentCreateRequest;
import com.peoplebase.api.organization.dto.DepartmentResponse;
import com.peoplebase.api.organization.dto.DepartmentUpdateRequest;
import com.peoplebase.api.organization.entity.Department;
import com.peoplebase.api.organization.repository.DepartmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class DepartmentService {

    private final DepartmentRepository departmentRepository;
    private final AuthorizationService authorization;
    private final OrganizationMutationSupport mutations;
    private final jakarta.persistence.EntityManager em;

    @Transactional(readOnly = true)
    public List<DepartmentResponse> getAll(Boolean active, String username) {
        var access = authorization.access(username);
        if (!globalCatalog(access)) {
            Long allowed = access.departmentId() == null ? access.teamDepartmentId() : access.departmentId();
            if (allowed == null || !canSee(access, allowed)) throw AuthorizationService.denied();
            Department department = getEntity(allowed);
            return active == null || department.isActive() == active ? List.of(toResponse(department, access)) : List.of();
        }
        List<Department> departments = active == null
                ? departmentRepository.findAll(Sort.by(Sort.Direction.ASC, "name"))
                : departmentRepository.findAllByActiveOrderByNameAsc(active);
        return departments.stream().map(department -> toResponse(department, access)).toList();
    }

    @Transactional(readOnly = true)
    public DepartmentResponse getById(Long id, String username) {
        var access = authorization.access(username);
        if (!globalCatalog(access) && !canSee(access, id)) throw AuthorizationService.denied();
        return toResponse(getEntity(id), access);
    }

    public DepartmentResponse create(DepartmentCreateRequest request, String username) {
        var access = authorization.access(username);
        authorization.requireOrganization(access, "department.create");
        mutations.lockDepartments();
        Department department = new Department();
        apply(department, request.code(), request.name(), request.description(), null);
        department.setActive(true);
        departmentRepository.saveAndFlush(department);
        mutations.audit(access, "DEPARTMENT_CREATE", department, java.util.Map.of());
        return toResponse(department, access);
    }

    public DepartmentResponse update(Long id, DepartmentUpdateRequest request, String username) {
        return update(id, request, username, null);
    }

    public DepartmentResponse update(Long id, DepartmentUpdateRequest request, String username, String expectedRevision) {
        var access = authorization.access(username);
        if (!canUpdate(access, id)) throw AuthorizationService.denied();
        mutations.lockDepartments();
        Department department = getEntity(id);
        mutations.refresh(department, expectedRevision);
        var before = OrganizationMutationSupport.snapshot(department);
        apply(department, request.code(), request.name(), request.description(), id);
        mutations.audit(access, "DEPARTMENT_UPDATE", department, before);
        return toResponse(department, access);
    }

    /** Bare status writes cannot bypass the approved reason/confirmation/revision command. */
    public DepartmentResponse updateStatus(Long id, boolean active, String username) {
        return updateStatus(id, active, username, null);
    }

    public DepartmentResponse updateStatus(Long id, boolean active, String username, String expectedRevision) {
        if (!canUpdate(authorization.access(username), id)) throw AuthorizationService.denied();
        throw new com.peoplebase.api.common.exception.BusinessRuleException(
                "Use the deactivation command with reason, confirmation and current revision. Reactivation is unavailable.");
    }

    private boolean globalCatalog(AuthorizationService.Access access) {
        return access.hasOrganization("organization.view") || access.hasOrganization("employee.create")
                || access.hasOrganization("employee.view");
    }

    private boolean canSee(AuthorizationService.Access access, Long departmentId) {
        var location = new AuthorizationService.Location(
                departmentId.equals(access.teamDepartmentId()) ? access.teamId() : null, departmentId);
        return access.covers("organization.view", null, location) || access.covers("employee.create", null, location)
                || access.covers("employee.view", null, location);
    }

    private boolean canUpdate(AuthorizationService.Access access, Long id) {
        return access.covers("department.update", null, new AuthorizationService.Location(null, id));
    }

    private void apply(Department department, String rawCode, String rawName, String description, Long id) {
        String code = TextNormalizer.code(rawCode);
        String name = TextNormalizer.required(rawName);
        ensureUnique(code, name, id);
        department.setCode(code);
        department.setName(name);
        department.setDescription(TextNormalizer.nullable(description));
    }

    private void ensureUnique(String code, String name, Long id) {
        boolean duplicateCode = id == null
                ? departmentRepository.existsByCodeIgnoreCase(code)
                : departmentRepository.existsByCodeIgnoreCaseAndIdNot(code, id);
        if (duplicateCode) {
            throw new DuplicateResourceException("Mã phòng ban đã tồn tại: " + code);
        }
        boolean duplicateName = id == null
                ? departmentRepository.existsByNameIgnoreCase(name)
                : departmentRepository.existsByNameIgnoreCaseAndIdNot(name, id);
        if (duplicateName) {
            throw new DuplicateResourceException("Tên phòng ban đã tồn tại: " + name);
        }
    }

    private Department getEntity(Long id) {
        return departmentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy phòng ban id=" + id));
    }

    private DepartmentResponse toResponse(Department department, AuthorizationService.Access access) {
        return new DepartmentResponse(
                department.getId(),
                department.getCode(),
                department.getName(),
                department.getDescription(),
                department.isActive(),
                department.isHrDepartment(),
                department.getCreatedAt(),
                department.getUpdatedAt(),
                canUpdate(access, department.getId()),
                department.isActive() && access.covers("employee.create", null, new AuthorizationService.Location(
                        department.getId().equals(access.teamDepartmentId()) ? access.teamId() : null, department.getId())),
                OrganizationMutationSupport.revision(department)
        );
    }
}
