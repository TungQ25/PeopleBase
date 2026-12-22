package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.Shift;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ShiftRepository extends JpaRepository<Shift, Long> {
    List<Shift> findAllByOrderByCodeAsc();
    boolean existsByCode(String code);
}
