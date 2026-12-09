package com.peoplebase.api.auth.service;

import com.peoplebase.api.audit.entity.AuditLog;
import com.peoplebase.api.auth.entity.UserAccount;
import com.peoplebase.api.common.snapshot.Snapshots.AuditData;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;

@Component
@RequiredArgsConstructor
class AuthAudit {
    private final EntityManager em;

    void record(UserAccount actor, String action, String targetType, Long targetId,
                Map<String, String> before, Map<String, String> after, String reason) {
        AuditLog entry = new AuditLog();
        entry.setActor(actor);
        entry.setActorUsername(actor == null ? "system" : actor.getUsername());
        entry.setAction(action);
        entry.setEntityType(targetType);
        entry.setEntityId(targetId);
        if (!before.isEmpty()) entry.setBeforeData(new AuditData(1, before));
        if (!after.isEmpty()) entry.setAfterData(new AuditData(1, after));
        entry.setReason(reason);
        entry.setOccurredAt(LocalDateTime.now(ZoneOffset.UTC));
        em.persist(entry);
    }

    void account(UserAccount actor, String action, UserAccount target) {
        record(actor, action, "UserAccount", target.getId(), Map.of(), Map.of("status", target.getStatus().name()), null);
    }
}
