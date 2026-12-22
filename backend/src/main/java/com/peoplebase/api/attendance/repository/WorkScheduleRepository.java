package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.WorkSchedule;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkScheduleRepository extends JpaRepository<WorkSchedule, Long> {
    List<WorkSchedule> findAllByOrderByCodeAscRevisionNoAsc();
    boolean existsByCode(String code);
}
