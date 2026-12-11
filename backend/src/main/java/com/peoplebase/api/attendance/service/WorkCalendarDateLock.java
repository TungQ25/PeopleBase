package com.peoplebase.api.attendance.service;

import com.peoplebase.api.common.exception.ConflictException;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Shared protocol for Calendar and future schedule/OT/payroll date-classification writers.
 * Acquire after authority locks, before Settings/source reads; hold until COMMIT and reread
 * Calendar after waiting. Acquire multiple dates in ascending order. All consumers that
 * classify dates, record evidence or seal date scopes must join this protocol before
 * integration; SQL FKs alone do not protect a previously absent calendar day.
 */
@Component
@RequiredArgsConstructor
public class WorkCalendarDateLock {
    private static final int NAMESPACE = 0x50424341; // PBCA, separate from unrelated advisory locks.
    private final EntityManager em;

    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(LocalDate date) {
        String isolation = (String) em.createNativeQuery("show transaction_isolation", String.class).getSingleResult();
        if (!"read committed".equals(isolation))
            throw new ConflictException("Thao tác Calendar cần transaction READ COMMITTED để đọc lại nguồn sau khi chờ khóa.");
        em.createNativeQuery("select 1 from pg_advisory_xact_lock(:namespace, cast(:date as date) - date '2000-01-01')", Integer.class)
                .setParameter("namespace", NAMESPACE).setParameter("date", date).getSingleResult();
    }
}
