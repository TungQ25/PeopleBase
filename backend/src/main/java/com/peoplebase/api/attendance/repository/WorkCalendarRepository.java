package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.WorkCalendarDay;
import com.peoplebase.api.attendance.enums.CalendarDayType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WorkCalendarRepository extends JpaRepository<WorkCalendarDay, Long> {
    @Query(value="""
            select d.id,d.calendar_date as "date",coalesce(a.day_type,d.day_type) as "dayType",
                coalesce(a.name,d.name) as name,d.created_by_id as "createdById",d.created_at as "createdAt",
                coalesce(a.active,true) as active,coalesce(a.revision_no,0) as "revisionNo"
            from work_calendar_days d left join lateral (select * from work_calendar_adjustments
                where calendar_day_id=d.id order by revision_no desc limit 1) a on true
            where d.calendar_date>=:from and d.calendar_date<:to order by d.calendar_date,d.id
            """,nativeQuery=true)
    List<CalendarState> states(@Param("from") LocalDate from,@Param("to") LocalDate to);

    @Query(value = """
            select d.id, d.calendar_date as "date", d.day_type as "dayType", d.name,
                   d.created_by_id as "createdById", d.created_at as "createdAt", true as active, 0 as "revisionNo"
            from work_calendar_days d where d.id=:id
            union all
            select d.id, d.calendar_date, a.day_type, a.name,
                   a.created_by_id, a.created_at, a.active, a.revision_no
            from work_calendar_days d join work_calendar_adjustments a on a.calendar_day_id=d.id
            where d.id=:id
            order by "revisionNo" desc
            """, nativeQuery = true)
    List<CalendarState> revisions(@Param("id") Long id);

    interface CalendarState {
        Long getId(); LocalDate getDate(); String getDayType(); String getName(); Long getCreatedById();
        Instant getCreatedAt(); boolean getActive(); int getRevisionNo();
    }
    boolean existsByCalendarDate(LocalDate date);
    Optional<WorkCalendarDay> findByCalendarDate(LocalDate date);

    @Query("select d from WorkCalendarDay d where d.calendarDate between :from and :to and (:type is null or d.dayType=:type) order by d.calendarDate, d.id")
    List<WorkCalendarDay> findDays(@Param("from") LocalDate from, @Param("to") LocalDate to, @Param("type") CalendarDayType type);

    /** Inspect date usage, including sources that captured the absence of a Calendar row. */
    @Query(value = """
            SELECT EXISTS(SELECT 1 FROM scheduled_shifts WHERE work_date=:date)
                OR EXISTS(SELECT 1 FROM attendance_results WHERE work_date=:date)
                OR EXISTS(SELECT 1 FROM overtime_request_details WHERE work_date=:date)
                OR EXISTS(SELECT 1 FROM payroll_work_credit_results WHERE work_date=:date)
                OR EXISTS(SELECT 1 FROM attendance_logs WHERE event_at >= :eventFrom AND event_at < :eventTo)
                OR EXISTS(SELECT 1 FROM attendance_log_revisions WHERE event_at >= :eventFrom AND event_at < :eventTo)
                OR EXISTS(SELECT 1 FROM attendance_period_versions v JOIN attendance_periods p ON p.id=v.period_id
                    WHERE v.sealed AND p.period_span @> CAST(:date AS date))
                OR EXISTS(SELECT 1 FROM payroll_periods p WHERE p.period_span @> CAST(:date AS date)
                    AND (p.status <> 'OPEN' OR EXISTS(SELECT 1 FROM payroll_source_snapshots s WHERE s.period_id=p.id AND s.sealed)))
            """, nativeQuery = true)
    boolean hasUsage(@Param("date") LocalDate date, @Param("eventFrom") Instant eventFrom, @Param("eventTo") Instant eventTo);
}
