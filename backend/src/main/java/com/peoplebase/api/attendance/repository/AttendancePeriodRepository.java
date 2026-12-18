package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.AttendancePeriod;
import com.peoplebase.api.attendance.entity.AttendancePeriodVersion;
import java.time.LocalDate;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AttendancePeriodRepository extends JpaRepository<AttendancePeriod, Long> {
    @Query("select v from AttendancePeriodVersion v where v.periodId=:id order by v.versionNo")
    List<AttendancePeriodVersion> findVersions(@Param("id") long id);

    List<AttendancePeriod> findByCycleIdAndStartDateLessThanEqualAndEndDateGreaterThanEqualOrderByStartDateDesc(
            long cycleId, LocalDate to, LocalDate from);

    List<AttendancePeriod> findAllByOrderByStartDateDescIdDesc();

    // Read scalar values after the lock wait, even if a managed entity was loaded earlier.
    @Query(value = """
            SELECT id, cycle_id AS "cycleId", start_date AS "startDate", end_date AS "endDate",
                   state, version, current_finalized_version_no AS "currentFinalizedVersionNo"
            FROM attendance_periods WHERE id=:id FOR UPDATE
            """, nativeQuery = true)
    Optional<LockedPeriod> lockHeader(@Param("id") long id);

    interface LockedPeriod {
        long getId();
        long getCycleId();
        LocalDate getStartDate();
        LocalDate getEndDate();
        AttendancePeriod.State getState();
        long getVersion();
        Integer getCurrentFinalizedVersionNo();
    }

    @Query("select v from AttendancePeriodVersion v where v.periodId=:period and v.versionNo=:version")
    Optional<AttendancePeriodVersion> findVersion(@Param("period") Long periodId, @Param("version") Integer versionNo);

    @Query(value = """
            SELECT period_version_id AS "periodVersionId",period_id AS "periodId",cycle_id AS "cycleId",
                cycle_schedule_id AS "cycleScheduleId",result_id AS "resultId",employee_id AS "employeeId",
                work_date AS "workDate",slot,schedule_id AS "scheduleId"
            FROM attendance_version_results WHERE period_version_id=:version ORDER BY employee_id,work_date,slot
            """, nativeQuery = true)
    List<Membership> findMembership(@Param("version") Long periodVersionId);

    @Query(value = """
            SELECT period_id AS "periodId",version_no AS "versionNo",reopened_by_id AS "reopenedById",
                reopened_at AS "reopenedAt",reason FROM attendance_period_reopens WHERE period_id=:period ORDER BY version_no
            """, nativeQuery = true)
    List<ReopenEvidence> findReopens(@Param("period") Long periodId);

    interface Membership {
        Long getPeriodVersionId(); Long getPeriodId(); Long getCycleId(); Long getCycleScheduleId(); Long getResultId();
        Long getEmployeeId(); LocalDate getWorkDate(); String getSlot(); Long getScheduleId();
    }
    interface ReopenEvidence {
        Long getPeriodId(); Integer getVersionNo(); Long getReopenedById(); Instant getReopenedAt(); String getReason();
    }
}
