package com.peoplebase.api.performance.repository;

import com.peoplebase.api.performance.entity.PerformanceCycle;
import org.springframework.data.jpa.repository.JpaRepository;

/** Foundation configuration only; review membership remains owned by the review workflow. */
public interface PerformanceCycleRepository extends JpaRepository<PerformanceCycle, Long> {}
