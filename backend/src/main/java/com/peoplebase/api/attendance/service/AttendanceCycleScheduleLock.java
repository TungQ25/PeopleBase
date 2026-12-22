package com.peoplebase.api.attendance.service;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import jakarta.persistence.EntityManager;
import java.util.Collection;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Shared Cycle-inclusion/consumer protocol: authority -> schedule IDs ascending -> Settings
 * -> reread inclusion and usage -> write, holding until COMMIT at READ COMMITTED.
 * Use explicit FOR UPDATE: weaker row locks may not conflict with FK key-share locks.
 * Pattern-based source FKs do not lock WorkSchedule, so future source/assignment/period
 * writers must participate and reread Cycle coverage after waiting before integration.
 */
@Component
@RequiredArgsConstructor
public class AttendanceCycleScheduleLock {
    private final EntityManager em;

    @Transactional(propagation = Propagation.MANDATORY)
    public void lockAll(Collection<Long> scheduleIds) {
        String isolation = (String) em.createNativeQuery("show transaction_isolation", String.class).getSingleResult();
        if (!"read committed".equals(isolation))
            throw new ConflictException("Thao tác Cycle cần READ COMMITTED để đọc lại nguồn sau khi chờ khóa.");
        for (Long id : scheduleIds.stream().distinct().sorted().toList()) {
            if (em.createNativeQuery("select id from work_schedules where id=:id for update", Long.class)
                    .setParameter("id", id).getResultList().isEmpty())
                throw new ResourceNotFoundException("Không tìm thấy lịch làm việc id=" + id);
        }
    }
}
