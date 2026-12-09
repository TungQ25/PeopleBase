package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.ScheduledShift;
import com.peoplebase.api.attendance.enums.AttendanceSlot;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ScheduledShiftRepository extends JpaRepository<ScheduledShift, Long> {
    List<ScheduledShift> findByEmployeeIdAndWorkDateOrderBySlotAscRevisionNoAsc(Long employeeId, LocalDate workDate);
    Optional<ScheduledShift> findByEmployeeIdAndWorkDateAndSlotAndRevisionNo(Long employeeId, LocalDate workDate,
                                                                          AttendanceSlot slot, Integer revisionNo);
}
