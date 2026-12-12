package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.AttendancePolicyVersion;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AttendancePolicyVersionRepository
        extends JpaRepository<AttendancePolicyVersion, Long> {
    List<AttendancePolicyVersion> findAllByOrderByRevisionNoAsc();
}
