package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.AttendanceResult;
import com.peoplebase.api.attendance.enums.AttendanceSlot;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AttendanceResultRepository extends JpaRepository<AttendanceResult, Long> {
    /** A date/slot can have several scheduled-shift and result revisions. */
    List<AttendanceResult> findByEmployeeIdAndWorkDateAndSlotOrderByScheduledShiftIdAscRevisionNoAsc(
            Long employeeId, LocalDate workDate, AttendanceSlot slot);

    Optional<AttendanceResult> findByScheduledShiftIdAndRevisionNo(Long scheduledShiftId, Integer revisionNo);

    /** Exact sealed membership survives later results, reopen and later publication. */
    @Query(value = """
            SELECT r.* FROM attendance_version_results m
            JOIN attendance_period_versions v ON v.id=m.period_version_id AND v.sealed
            JOIN attendance_results r ON r.id=m.result_id
            WHERE m.period_version_id=:version AND m.employee_id=:employee
            ORDER BY m.work_date,m.slot
            """, nativeQuery = true)
    List<AttendanceResult> findSealedResults(@Param("version") Long periodVersionId, @Param("employee") Long employeeId);
}
