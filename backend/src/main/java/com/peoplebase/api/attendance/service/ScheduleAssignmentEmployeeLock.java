package com.peoplebase.api.attendance.service;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import jakarta.persistence.EntityManager;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * After authority locks: existing Lifecycle Workflow IDs ascending -> Employee FOR UPDATE
 * -> verify Workflow membership -> Schedule locks -> Settings/source rereads -> COMMIT.
 * Workflow-before-Employee follows source application order; do not acquire new Workflow
 * locks after the Employee lock. A source inserted while waiting requires a fresh attempt.
 * The full Employee lock serializes scalar edits and new child FKs; existing Workflow
 * SHARE locks freeze approval transitions. Future source/capture/seal writers must join
 * the authority/employee protocol before integration, including absent-source capture.
 */
@Component
@RequiredArgsConstructor
public class ScheduleAssignmentEmployeeLock {
    private final EntityManager em;

    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(Long employeeId) {
        String isolation = (String) em.createNativeQuery("show transaction_isolation", String.class).getSingleResult();
        if (!"read committed".equals(isolation))
            throw new ConflictException("Assignment cần READ COMMITTED để đọc lại nguồn sau khi chờ khóa.");
        List<Long> before = sourceIds(employeeId);
        for (Long id : before)
            em.createNativeQuery("select id from workflow_requests where id=:id for share", Long.class).setParameter("id", id).getResultList();
        if (em.createNativeQuery("select id from employees where id=:id for update", Long.class)
                .setParameter("id", employeeId).getResultList().isEmpty())
            throw new ResourceNotFoundException("Không tìm thấy nhân viên id=" + employeeId);
        if (!before.equals(sourceIds(employeeId)))
            throw new ConflictException("Nguồn Lifecycle đã thay đổi trong lúc chờ khóa. Vui lòng thực hiện lại.");
    }

    @SuppressWarnings("unchecked")
    private List<Long> sourceIds(Long employeeId) {
        return em.createNativeQuery("""
                select id from workflow_requests where target_employee_id=:employee
                    and request_type in ('PERSONNEL_CHANGE','TEMPORARY_INACTIVE','RESIGNATION') order by id
                """, Long.class).setParameter("employee", employeeId).getResultList();
    }
}
