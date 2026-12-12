package com.peoplebase.api.organization.service;

import com.peoplebase.api.common.exception.DuplicateResourceException;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.common.util.TextNormalizer;
import com.peoplebase.api.organization.dto.PositionCreateRequest;
import com.peoplebase.api.organization.dto.PositionResponse;
import com.peoplebase.api.organization.dto.PositionUpdateRequest;
import com.peoplebase.api.organization.entity.Position;
import com.peoplebase.api.organization.repository.PositionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional
public class PositionService {

    private final PositionRepository positionRepository;
    private final AuthorizationService authorization;
    private final OrganizationMutationSupport mutations;

    @Transactional(readOnly = true)
    public List<PositionResponse> getAll(Boolean active, String username) {
        requireCatalog(username);
        List<Position> positions = active == null
                ? positionRepository.findAll(Sort.by(Sort.Direction.ASC, "name"))
                : positionRepository.findAllByActiveOrderByNameAsc(active);
        return positions.stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public PositionResponse getById(Long id, String username) {
        requireCatalog(username);
        return toResponse(getEntity(id));
    }

    public PositionResponse create(PositionCreateRequest request, String username) {
        var access = authorization.access(username);
        authorization.requireOrganization(access, "position.create");
        mutations.lockPositions();
        Position position = new Position();
        apply(position, request.code(), request.name(), request.description(), request.responsibilities(), null);
        position.setActive(true);
        positionRepository.saveAndFlush(position);
        mutations.audit(access, "POSITION_CREATE", position, java.util.Map.of());
        return toResponse(position);
    }

    public PositionResponse update(Long id, PositionUpdateRequest request, String username) {
        return update(id, request, username, null);
    }

    public PositionResponse update(Long id, PositionUpdateRequest request, String username, String expectedRevision) {
        requireUpdate(id, username);
        mutations.lockPositions();
        Position position = getEntity(id);
        mutations.refresh(position, expectedRevision);
        var before = OrganizationMutationSupport.snapshot(position);
        apply(position, request.code(), request.name(), request.description(), request.responsibilities(), id);
        mutations.audit(authorization.access(username), "POSITION_UPDATE", position, before);
        return toResponse(position);
    }

    /** Bare status writes cannot bypass the approved reason/confirmation/revision command. */
    public PositionResponse updateStatus(Long id, boolean active, String username) {
        return updateStatus(id, active, username, null);
    }

    public PositionResponse updateStatus(Long id, boolean active, String username, String expectedRevision) {
        requireUpdate(id, username);
        throw new com.peoplebase.api.common.exception.BusinessRuleException(
                "Use the deactivation command with reason, confirmation and current revision. Reactivation is unavailable.");
    }

    private void requireCatalog(String username) {
        var access = authorization.access(username);
        if (!access.hasOrganization("organization.view") && !access.has("employee.create")) throw AuthorizationService.denied();
    }

    private void requireUpdate(Long id, String username) {
        authorization.requireOrganization(authorization.access(username), "position.update");
    }

    private void apply(Position position, String rawCode, String rawName, String description, String responsibilities, Long id) {
        String code = TextNormalizer.code(rawCode);
        String name = TextNormalizer.required(rawName);
        ensureUnique(code, name, id);
        position.setCode(code);
        position.setName(name);
        position.setDescription(TextNormalizer.nullable(description));
        position.setResponsibilities(TextNormalizer.nullable(responsibilities));
    }

    private void ensureUnique(String code, String name, Long id) {
        boolean duplicateCode = id == null
                ? positionRepository.existsByCodeIgnoreCase(code)
                : positionRepository.existsByCodeIgnoreCaseAndIdNot(code, id);
        if (duplicateCode) {
            throw new DuplicateResourceException("Mã chức danh đã tồn tại: " + code);
        }
        boolean duplicateName = id == null
                ? positionRepository.existsByNameIgnoreCase(name)
                : positionRepository.existsByNameIgnoreCaseAndIdNot(name, id);
        if (duplicateName) {
            throw new DuplicateResourceException("Tên chức danh đã tồn tại: " + name);
        }
    }

    private Position getEntity(Long id) {
        return positionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy chức danh id=" + id));
    }

    private PositionResponse toResponse(Position position) {
        return new PositionResponse(
                position.getId(),
                position.getCode(),
                position.getName(),
                position.getDescription(),
                position.getResponsibilities(),
                position.isActive(),
                position.getCreatedAt(),
                position.getUpdatedAt(),
                OrganizationMutationSupport.revision(position)
        );
    }
}
