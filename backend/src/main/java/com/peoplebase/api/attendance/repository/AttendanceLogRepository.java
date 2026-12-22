package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.AttendanceLog;
import com.peoplebase.api.attendance.entity.AttendanceLogRevision;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AttendanceLogRepository extends JpaRepository<AttendanceLog, Long> {
    List<AttendanceLog> findByEmployeeIdOrderByEventAtAscIdAsc(Long employeeId);

    Optional<AttendanceLog> findByIdempotencyKey(String idempotencyKey);

    @Query("select r from AttendanceLogRevision r where r.logId=:log order by r.revisionNo")
    List<AttendanceLogRevision> findRevisions(@Param("log") Long logId);

    /** Exact match evidence, including V9 provenance; never selects an implicit latest match. */
    @Query(value = """
            SELECT id,log_id AS "logId",log_revision_id AS "logRevisionId",employee_id AS "employeeId",
                event_type AS "eventType",event_at AS "eventAt",match_revision AS "matchRevision",
                match_status AS "matchStatus",scheduled_shift_id AS "scheduledShiftId",matched_at AS "matchedAt",
                actor_id AS "actorId",overtime_detail_id AS "overtimeDetailId",overtime_work_date AS "overtimeWorkDate",
                CAST(overtime_covered_period AS text) AS "overtimeCoveredPeriod"
            FROM attendance_log_matches WHERE log_id=:log AND match_revision=:revision
            """, nativeQuery = true)
    Optional<MatchEvidence> findMatch(@Param("log") Long logId, @Param("revision") Integer revision);

    /** Configuration evidence only; this does not authorize a client IP or perform network validation. */
    @Query(value = """
            SELECT id,code,revision_no AS "revisionNo",CAST(network AS text) AS network,
                effective_from AS "effectiveFrom",effective_to AS "effectiveTo",created_by_id AS "createdById",
                created_at AS "createdAt" FROM allowed_company_networks WHERE id=:id
            """, nativeQuery = true)
    Optional<NetworkEvidence> findNetwork(@Param("id") Long id);

    interface MatchEvidence {
        Long getId(); Long getLogId(); Long getLogRevisionId(); Long getEmployeeId(); String getEventType();
        Instant getEventAt(); Integer getMatchRevision(); String getMatchStatus(); Long getScheduledShiftId();
        Instant getMatchedAt(); Long getActorId(); Long getOvertimeDetailId(); LocalDate getOvertimeWorkDate();
        String getOvertimeCoveredPeriod();
    }
    interface NetworkEvidence {
        Long getId(); String getCode(); Integer getRevisionNo(); String getNetwork();
        Instant getEffectiveFrom(); Instant getEffectiveTo(); Long getCreatedById(); Instant getCreatedAt();
    }
}
