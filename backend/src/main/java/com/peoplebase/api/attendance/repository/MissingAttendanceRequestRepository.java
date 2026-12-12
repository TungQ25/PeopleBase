package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.MissingAttendanceRequest;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface MissingAttendanceRequestRepository extends Repository<MissingAttendanceRequest, Long> {
    @Query("""
            select m from MissingAttendanceRequest m join fetch m.workflowRequest
            where m.id = :id
            """)
    Optional<MissingAttendanceRequest> findWithWorkflow(@Param("id") long id);

    // The caller owns the workflow transaction. V7 increments the workflow version on insert.
    @Modifying
    @Query(value = """
            insert into missing_attendance_requests
                (request_id, target_employee_id, scheduled_shift_id, event_type,
                 proposed_event_at, intake_source, received_at)
            select w.id, w.target_employee_id, :shift, :event, :proposed, :source, :received
            from workflow_requests w
            where w.id = :id and w.request_type = 'MISSING_ATTENDANCE' and w.status = 'DRAFT'
            for update of w
            """, nativeQuery = true)
    int insertDraftPayload(
            @Param("id") long id,
            @Param("shift") long shift,
            @Param("event") String event,
            @Param("proposed") Instant proposed,
            @Param("source") String source,
            @Param("received") Instant received);
}
