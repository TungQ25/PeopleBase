package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.ScheduledShift;
import java.time.LocalDate;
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
