package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.ShiftRevision;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ShiftRevisionRepository extends JpaRepository<ShiftRevision, Long> {
    List<ShiftRevision> findByShiftIdOrderByRevisionNoAsc(Long shiftId);
    List<ShiftRevision> findByShiftIdInOrderByShiftIdAscRevisionNoAsc(Collection<Long> shiftIds);
}
