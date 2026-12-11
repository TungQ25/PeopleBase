package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.AttendanceCycle;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AttendanceCycleRepository extends JpaRepository<AttendanceCycle, Long> {
    boolean existsByCode(String code);
    List<AttendanceCycle> findAllByOrderByCodeAscRevisionNoAsc();
}
