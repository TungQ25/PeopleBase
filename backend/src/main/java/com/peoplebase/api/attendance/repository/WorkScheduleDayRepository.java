package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.attendance.entity.WorkScheduleDay;
import com.peoplebase.api.attendance.entity.WorkScheduleDayId;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WorkScheduleDayRepository extends JpaRepository<WorkScheduleDay, WorkScheduleDayId> {
    @Query("select d from WorkScheduleDay d where d.id.scheduleId in :ids order by d.id.scheduleId, d.id.weekday, d.id.slot")
    List<WorkScheduleDay> findDays(@Param("ids") Collection<Long> scheduleIds);
}
