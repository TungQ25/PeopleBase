package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.ScheduledShift;
import java.time.LocalDate;
import java.time.Instant;
import java.util.List;
import org.springframework.data.repository.Repository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ScheduleCorrectionRepository extends Repository<ScheduledShift, Long> {
    @Query(
            value =
                    """
select id,work_date as "workDate",revision_no as "revisionNo",anchor_shift_id as "anchorShiftId",
    schedule_id as "scheduleId",cycle_inclusion_id as "inclusionId",organization_settings_id as "settingsId",
    business_timezone as timezone,calendar_day_id as "calendarId",calendar_type as "calendarType",
    calendar_revision_no as "calendarRevisionNo"
from current_schedule_source_corrections where employee_id=:employee and work_date>=:from and work_date<:to order by work_date
""",
            nativeQuery = true)
    List<CorrectionSource> current(
            @Param("employee") Long employee,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    @Query(
            value =
                    "select shift_revision_id from schedule_source_correction_slots where"
                            + " correction_id=:id order by slot",
            nativeQuery = true)
    List<Long> revisionIds(@Param("id") Long id);

    @Query(
            value =
                    """
select distinct work_date as "workDate",issue_id as "issueId" from pending_schedule_source_reconciliation
where employee_id=:employee and work_date>=:from and work_date<:to order by "workDate","issueId"
""",
            nativeQuery = true)
    List<PendingIssue> pending(
            @Param("employee") Long employee,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    interface PendingIssue {
        LocalDate getWorkDate();

        Long getIssueId();
    }

    @Query(value = """
        select c.work_date from current_schedule_source_corrections c
        where c.employee_id=:employee and c.work_date>=:from and c.work_date<:to
            and exists(select 1 from schedule_source_reconciliations r where r.employee_id=c.employee_id and r.work_date=c.work_date)
            and not exists(select 1 from current_schedule_source_reconciliations r where r.correction_id=c.id)
        order by c.work_date
        """, nativeQuery = true)
    List<LocalDate> staleReconciliations(@Param("employee") Long employee,@Param("from") LocalDate from,@Param("to") LocalDate to);

    @Query(
            value =
                    """
select id,work_date as "workDate",revision_no as "revisionNo",anchor_shift_id as "anchorShiftId",
    schedule_id as "scheduleId",cycle_inclusion_id as "inclusionId",organization_settings_id as "settingsId",
    business_timezone as timezone,calendar_day_id as "calendarId",calendar_type as "calendarType",
    calendar_revision_no as "calendarRevisionNo",reason,created_by_id as "createdById",created_at as "createdAt"
from schedule_source_corrections where employee_id=:employee and work_date>=:from and work_date<:to
order by work_date,revision_no
""",
            nativeQuery = true)
    List<HistorySource> history(
            @Param("employee") Long employee,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    @Query(
            value =
                    """
select v.id,v.result_id as "resultId",v.match_id as "matchId",v.reconciliation_run_id as "reconciliationRunId",v.issue_id as "issueId",
    i.state as "issueState",i.blocking from schedule_source_invalidations v
join attendance_issues i on i.id=v.issue_id where v.correction_id=:correction order by v.id
""",
            nativeQuery = true)
    List<InvalidationSource> invalidations(@Param("correction") Long correction);

    interface HistorySource extends CorrectionSource {
        String getReason();

        Long getCreatedById();

        Instant getCreatedAt();
    }

    interface InvalidationSource {
        Long getId();

        Long getResultId();

        Long getMatchId();

        Long getReconciliationRunId();

        Long getIssueId();

        String getIssueState();

        boolean getBlocking();
    }

    interface CorrectionSource {
        Long getId();

        LocalDate getWorkDate();

        int getRevisionNo();

        Long getAnchorShiftId();

        Long getScheduleId();

        Long getInclusionId();

        Long getSettingsId();

        String getTimezone();

        Long getCalendarId();

        String getCalendarType();

        int getCalendarRevisionNo();
    }
}
