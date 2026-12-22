package com.peoplebase.api.organization.service;

import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.entity.BaseEntity;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import com.peoplebase.api.organization.entity.Department;
import com.peoplebase.api.organization.entity.Position;
import com.peoplebase.api.organization.entity.Team;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

/** PostgreSQL catalog writes are serialized, including case-insensitive uniqueness probes. */
@Component
@RequiredArgsConstructor
class OrganizationMutationSupport {
    private final EntityManager em;

    void lockDepartments() {
        em.createNativeQuery("LOCK TABLE departments IN SHARE ROW EXCLUSIVE MODE").executeUpdate();
    }

    void lockPositions() {
        em.createNativeQuery("LOCK TABLE positions IN SHARE ROW EXCLUSIVE MODE").executeUpdate();
    }

    void lockHierarchy() {
        // Same leading lock order as EmployeeAssignmentService: Team -> Department -> Position.
        em.createNativeQuery("LOCK TABLE teams, departments, positions, employee_assignments, manager_assignments IN EXCLUSIVE MODE").executeUpdate();
    }

    void refresh(BaseEntity entity, String expected) {
        // Authorization may already have loaded the same entity into the persistence context.
        em.refresh(entity);
        if (expected != null && !expected.replace("\"", "").equals(revision(entity))) {
            throw new ConflictException("This record has changed. Reload it before saving again.");
        }
    }

    static Map<String, String> snapshot(BaseEntity entity) {
        var data = new TreeMap<String, String>();
        if (entity instanceof Department d) {
            data.put("code", d.getCode()); data.put("name", d.getName());
            data.put("description", value(d.getDescription())); data.put("active", String.valueOf(d.isActive()));
            data.put("hrDepartment", String.valueOf(d.isHrDepartment()));
        } else if (entity instanceof Team t) {
            data.put("code",t.getCode()); data.put("name",t.getName()); data.put("description",value(t.getDescription()));
            data.put("departmentId",t.getDepartment().getId().toString()); data.put("active",String.valueOf(t.isActive()));
            data.put("version",String.valueOf(t.getVersion()));
        } else if (entity instanceof Position p) {
            data.put("code", p.getCode()); data.put("name", p.getName());
            data.put("description", value(p.getDescription())); data.put("active", String.valueOf(p.isActive()));
            data.put("responsibilities", value(p.getResponsibilities()));
        }
        return data;
    }

    static String revision(BaseEntity entity) {
        try {
            var source = new StringBuilder().append(entity.getId()).append('|').append(entity.getUpdatedAt());
            snapshot(entity).forEach((key, value) -> source.append('|').append(key.length()).append(':').append(key)
                    .append('|').append(value.length()).append(':').append(value));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(source.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    void audit(AuthorizationService.Access actor, String action, BaseEntity entity, Map<String, String> before) {
        audit(actor,action,entity,before,null);
    }

    void audit(AuthorizationService.Access actor, String action, BaseEntity entity, Map<String, String> before, String reason) {
        em.flush();
        // Read back PostgreSQL timestamp precision so a freshly returned revision is immediately reusable.
        em.refresh(entity);
        String type = entity instanceof Department ? "Department" : entity instanceof Team ? "Team" : "Position";
        auditDecision(actor, action, type, entity.getId(), before, snapshot(entity), reason);
    }

    void auditDecision(AuthorizationService.Access actor, String action, String type, Long id,
                       Map<String, String> before, Map<String, String> after, String reason) {
        var entry = new AuditLog();
        UserAccount account = em.getReference(UserAccount.class, actor.accountId());
        entry.setActor(account); entry.setActorUsername(account.getUsername());
        entry.setAction(action); entry.setEntityType(type);
        entry.setReason(reason);
        entry.setEntityId(id); entry.setOccurredAt(LocalDateTime.now(ZoneOffset.UTC));
        if (!before.isEmpty()) entry.setBeforeData(new AuditData(1, before));
        entry.setAfterData(new AuditData(1, after));
        try {
            em.persist(entry);
            em.flush();
        } catch (org.hibernate.exception.ConstraintViolationException failure) {
            throw new ConflictException("Không thể ghi nhật ký. Giao dịch đã được hủy.");
        }
    }

    private static String value(String value) { return value == null ? "" : value; }
}
