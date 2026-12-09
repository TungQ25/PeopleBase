package com.peoplebase.api.performance.repository;

import com.peoplebase.api.performance.entity.*;
import com.peoplebase.api.performance.enums.*;
import java.time.Instant;
import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** V10 readers preserve exact source keys; no scoring or review workflow is implemented here. */
public interface KPIAssignmentRepository extends JpaRepository<EmployeeKPIAssignment, Long> {
    List<EmployeeKPIAssignment> findByCycleIdAndEmployeeIdOrderById(Long cycleId, Long employeeId);

    @Query("select r from KPIAssignmentRevision r where r.id.assignmentId=:assignment and r.id.revisionNo=:revision")
    Optional<KPIAssignmentRevision> findRevision(@Param("assignment") Long assignmentId, @Param("revision") Integer revisionNo);

    @Query("select r from KPIAssignmentRevision r, EmployeeKPIAssignment a where a.id=:assignment and r.id.assignmentId=a.id and r.id.revisionNo=a.currentRevisionNo")
    Optional<KPIAssignmentRevision> findCurrentRevision(@Param("assignment") Long assignmentId);

    @Query(value = """
            SELECT s.id AS "id",
                s.assignment_id AS "assignmentId",
                s.assignment_revision_no AS "assignmentRevisionNo",
                s.employee_id AS "employeeId",
                s.cycle_id AS "cycleId",
                s.measurement_unit AS "measurementUnit",
                s.scoring_method AS "scoringMethod",
                s.reported_actual AS "reportedActual",
                s.observed_at AS "observedAt",
                s.recorded_at AS "recordedAt",
                s.actor_id AS "actorId",
                s.note AS "note",
                s.idempotency_key AS "idempotencyKey"
            FROM kpi_progress s WHERE s.assignment_id=:assignment AND s.assignment_revision_no=:revision ORDER BY s.observed_at,s.id
            """, nativeQuery = true)
    List<Progress> findProgress(@Param("assignment") Long assignmentId, @Param("revision") Integer revisionNo);

    @Query(value = """
            SELECT s.id AS "id",
                s.assignment_id AS "assignmentId",
                s.assignment_revision_no AS "assignmentRevisionNo",
                s.employee_id AS "employeeId",
                s.cycle_id AS "cycleId",
                s.measurement_unit AS "measurementUnit",
                s.scoring_method AS "scoringMethod",
                s.progress_id AS "progressId",
                s.source_kind AS "sourceKind",
                s.required_system_source AS "requiredSystemSource",
                s.asset_id AS "assetId",
                s.attendance_version_id AS "attendanceVersionId",
                s.attendance_result_id AS "attendanceResultId",
                s.leave_request_id AS "leaveRequestId",
                s.leave_request_type AS "leaveRequestType",
                s.overtime_confirmation_id AS "overtimeConfirmationId",
                s.overtime_detail_id AS "overtimeDetailId",
                s.overtime_version_no AS "overtimeVersionNo",
                s.actor_id AS "actorId",
                s.recorded_at AS "recordedAt",
                s.note AS "note"
            FROM kpi_evidence s WHERE s.assignment_id=:assignment AND s.assignment_revision_no=:revision ORDER BY s.id
            """, nativeQuery = true)
    List<Evidence> findEvidence(@Param("assignment") Long assignmentId, @Param("revision") Integer revisionNo);

    @Query(value = """
            SELECT s.id AS "id",
                s.assignment_id AS "assignmentId",
                s.assignment_revision_no AS "assignmentRevisionNo",
                s.employee_id AS "employeeId",
                s.cycle_id AS "cycleId",
                s.measurement_unit AS "measurementUnit",
                s.scoring_method AS "scoringMethod",
                s.verified_actual AS "verifiedActual",
                s.verified_evidence_id AS "verifiedEvidenceId",
                s.computed_score AS "computedScore",
                s.reviewed_score AS "reviewedScore",
                s.final_score AS "finalScore",
                s.reviewer_id AS "reviewerId",
                s.reviewed_at AS "reviewedAt",
                s.override_evidence_id AS "overrideEvidenceId",
                s.override_reason AS "overrideReason"
            FROM kpi_assessments s WHERE s.id=:id
            """, nativeQuery = true)
    Optional<Assessment> findAssessment(@Param("id") Long id);

    interface Progress {
        Long getId();
        Long getAssignmentId();
        Integer getAssignmentRevisionNo();
        Long getEmployeeId();
        Long getCycleId();
        KPIMeasurementUnit getMeasurementUnit();
        KPIScoringMethod getScoringMethod();
        BigDecimal getReportedActual();
        Instant getObservedAt();
        Instant getRecordedAt();
        Long getActorId();
        String getNote();
        String getIdempotencyKey();
    }

    interface Evidence {
        Long getId();
        Long getAssignmentId();
        Integer getAssignmentRevisionNo();
        Long getEmployeeId();
        Long getCycleId();
        KPIMeasurementUnit getMeasurementUnit();
        KPIScoringMethod getScoringMethod();
        Long getProgressId();
        String getSourceKind();
        String getRequiredSystemSource();
        Long getAssetId();
        Long getAttendanceVersionId();
        Long getAttendanceResultId();
        Long getLeaveRequestId();
        String getLeaveRequestType();
        Long getOvertimeConfirmationId();
        Long getOvertimeDetailId();
        Integer getOvertimeVersionNo();
        Long getActorId();
        Instant getRecordedAt();
        String getNote();
    }

    interface Assessment {
        Long getId();
        Long getAssignmentId();
        Integer getAssignmentRevisionNo();
        Long getEmployeeId();
        Long getCycleId();
        KPIMeasurementUnit getMeasurementUnit();
        KPIScoringMethod getScoringMethod();
        BigDecimal getVerifiedActual();
        Long getVerifiedEvidenceId();
        BigDecimal getComputedScore();
        BigDecimal getReviewedScore();
        BigDecimal getFinalScore();
        Long getReviewerId();
        Instant getReviewedAt();
        Long getOverrideEvidenceId();
        String getOverrideReason();
    }
}
