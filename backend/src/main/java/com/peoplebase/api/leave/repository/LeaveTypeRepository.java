package com.peoplebase.api.leave.repository;

import com.peoplebase.api.leave.entity.LeaveType;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LeaveTypeRepository extends JpaRepository<LeaveType, String> {
    List<LeaveType> findAllByOrderByCodeAsc();
}
