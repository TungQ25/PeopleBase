package com.peoplebase.api.leave.repository;

import com.peoplebase.api.leave.entity.LeaveRequest;
import com.peoplebase.api.leave.entity.LeaveRequestDay;
import com.peoplebase.api.leave.entity.LeaveCancellationRequest;
import com.peoplebase.api.attendance.enums.AttendanceSlot;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.time.LocalDate;
import java.time.Instant;

public interface LeaveRequestRepository extends JpaRepository<LeaveRequest, Long> {

    /** Requester is an account; target Employee is a separate query and may be a different person. */
    @Query("select request from LeaveRequest request where request.workflowRequest.requester.id = :requesterId order by request.workflowRequest.createdAt desc, request.id desc")
    List<LeaveRequest> findByRequesterIdOrderByCreatedAtDesc(@Param("requesterId") Long requesterId);

    @Query("select request from LeaveRequest request where request.employeeId = :employee order by request.workflowRequest.createdAt desc, request.id desc")
    List<LeaveRequest> findByTargetEmployeeIdOrderByCreatedAtDesc(@Param("employee") Long employeeId);

    @Query("select day from LeaveRequestDay day where day.id.requestId=:request and day.id.workDate=:date and day.id.slot=:slot")
    Optional<LeaveRequestDay> findDay(@Param("request") Long requestId, @Param("date") LocalDate date, @Param("slot") AttendanceSlot slot);

    @Query("select c from LeaveCancellationRequest c where c.originalLeaveRequestId=:original order by c.id")
    List<LeaveCancellationRequest> findCancellations(@Param("original") Long originalRequestId);

    /** Stable append-only decision evidence, including evidence surviving cancellation of the original. */
    @Query(value = """
            SELECT request_id AS "requestId",employee_id AS "employeeId",request_type AS "requestType",
                decision_id AS "decisionId",approved_at AS "approvedAt",original_leave_request_id AS "originalLeaveRequestId"
            FROM leave_approval_evidence WHERE request_id=:request
            """, nativeQuery = true)
    Optional<ApprovalEvidence> findApprovalEvidence(@Param("request") Long requestId);

    interface ApprovalEvidence {
        Long getRequestId(); Long getEmployeeId(); String getRequestType(); Long getDecisionId();
        Instant getApprovedAt(); Long getOriginalLeaveRequestId();
    }
}
