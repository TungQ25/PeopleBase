package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.AttendanceIssue;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AssignmentIssueRepository extends JpaRepository<AttendanceIssue, Long> {
    List<AttendanceIssue> findByScheduleAssignmentIdInAndCodeOrderByIdAsc(Collection<Long> ids, AttendanceIssue.Code code);
}
