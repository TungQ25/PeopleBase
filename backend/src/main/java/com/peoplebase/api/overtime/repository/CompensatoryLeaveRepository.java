package com.peoplebase.api.overtime.repository;

import com.peoplebase.api.overtime.entity.*;
import com.peoplebase.api.overtime.enums.*;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.data.repository.Repository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Minute accounts and exact append-only entries, separate from the V8 annual day ledger. */
public interface CompensatoryLeaveRepository extends Repository<CompensatoryLeaveAccount, Long> {
    Optional<CompensatoryLeaveAccount> findByEmployeeId(Long employeeId);

    @Query(value = """
            SELECT l.employee_id AS "employeeId",
                l.entry_no AS "entryNo",
                l.previous_entry_no AS "previousEntryNo",
                l.entry_kind AS "entryKind",
                l.minutes AS "minutes",
                l.delta_seconds AS "deltaSeconds",
                l.remainder_before AS "remainderBefore",
                l.remainder_after AS "remainderAfter",
                l.leave_request_id AS "leaveRequestId",
                l.available_before AS "availableBefore",
                l.available_after AS "availableAfter",
                l.posting_id AS "postingId",
                l.confirmation_id AS "confirmationId",
                l.confirmed_seconds AS "confirmedSeconds",
                l.window_id AS "windowId",
                l.comp_policy_id AS "compPolicyId",
                l.credit_minutes_per_ot_minute AS "creditMinutesPerOtMinute",
                l.posting_kind AS "postingKind",
                l.compensation_type AS "compensationType",
                l.reverses_entry_no AS "reversesEntryNo",
                l.reverses_entry_kind AS "reversesEntryKind",
                l.reverses_minutes AS "reversesMinutes",
                l.actor_id AS "actorId",
                l.recorded_at AS "recordedAt",
                l.reason AS "reason",
                l.evidence_asset_id AS "evidenceAssetId",
                l.idempotency_key AS "idempotencyKey"
            FROM compensatory_leave_ledger l WHERE l.employee_id=:employee ORDER BY l.entry_no
            """, nativeQuery = true)
    List<Entry> findEntries(@Param("employee") Long employeeId);

    @Query(value = """
            SELECT l.employee_id AS "employeeId",
                l.entry_no AS "entryNo",
                l.previous_entry_no AS "previousEntryNo",
                l.entry_kind AS "entryKind",
                l.minutes AS "minutes",
                l.delta_seconds AS "deltaSeconds",
                l.remainder_before AS "remainderBefore",
                l.remainder_after AS "remainderAfter",
                l.leave_request_id AS "leaveRequestId",
                l.available_before AS "availableBefore",
                l.available_after AS "availableAfter",
                l.posting_id AS "postingId",
                l.confirmation_id AS "confirmationId",
                l.confirmed_seconds AS "confirmedSeconds",
                l.window_id AS "windowId",
                l.comp_policy_id AS "compPolicyId",
                l.credit_minutes_per_ot_minute AS "creditMinutesPerOtMinute",
                l.posting_kind AS "postingKind",
                l.compensation_type AS "compensationType",
                l.reverses_entry_no AS "reversesEntryNo",
                l.reverses_entry_kind AS "reversesEntryKind",
                l.reverses_minutes AS "reversesMinutes",
                l.actor_id AS "actorId",
                l.recorded_at AS "recordedAt",
                l.reason AS "reason",
                l.evidence_asset_id AS "evidenceAssetId",
                l.idempotency_key AS "idempotencyKey"
            FROM compensatory_leave_ledger l WHERE l.employee_id=:employee AND l.entry_no=:entry
            """, nativeQuery = true)
    Optional<Entry> findEntry(@Param("employee") Long employeeId, @Param("entry") Long entryNo);

    interface Entry {
        Long getEmployeeId();
        Long getEntryNo();
        Long getPreviousEntryNo();
        String getEntryKind();
        Long getMinutes();
        BigDecimal getDeltaSeconds();
        BigDecimal getRemainderBefore();
        BigDecimal getRemainderAfter();
        Long getLeaveRequestId();
        Long getAvailableBefore();
        Long getAvailableAfter();
        Long getPostingId();
        Long getConfirmationId();
        BigDecimal getConfirmedSeconds();
        Long getWindowId();
        Long getCompPolicyId();
        BigDecimal getCreditMinutesPerOtMinute();
        String getPostingKind();
        String getCompensationType();
        Long getReversesEntryNo();
        String getReversesEntryKind();
        Long getReversesMinutes();
        Long getActorId();
        Instant getRecordedAt();
        String getReason();
        Long getEvidenceAssetId();
        String getIdempotencyKey();
    }
}
