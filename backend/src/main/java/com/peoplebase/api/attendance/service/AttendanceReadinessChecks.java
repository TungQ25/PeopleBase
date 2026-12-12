package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.AttendanceExceptionDtos.DayBlockers;
import com.peoplebase.api.attendance.repository.AttendanceExceptionReadRepository;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class AttendanceReadinessChecks {
    private final AttendanceExceptionReadRepository exceptions;
    private final ScheduleSourceCorrectionService corrections;

    List<DayBlockers> blockers(long employee, long period, Long cycle, List<Map<String,Object>> days,
                               Function<LocalDate,String> timezone, Map<LocalDate,Boolean> locks) {
        var blocked = new ArrayList<DayBlockers>();
        for (var day : days) {
            var value = day.get("work_date");
            var date = value instanceof LocalDate d ? d : ((java.sql.Date) value).toLocalDate();
            var flags = new ArrayList<String>();
            if (!Objects.equals(cycle, day.get("cycle_id"))) flags.add("CYCLE_NOT_COVERED");
            if (locks.computeIfAbsent(date, d -> corrections.locked(d, period))) flags.add("LOCKED_SOURCE");
            if (Boolean.TRUE.equals(day.get("ot_blocked"))) flags.add("OVERTIME_BLOCKED");
            if (Boolean.TRUE.equals(day.get("leave_conflict"))) flags.add("LEAVE_ATTENDANCE_CONFLICT");
            var ids = (String) day.get("issue_ids");
            var issues = ids == null ? List.<Long>of() : Arrays.stream(ids.split(",")).map(Long::valueOf).toList();
            if (!issues.isEmpty()) flags.add("OPEN_ISSUES");
            int current = ((Number) day.get("current_count")).intValue();
            if (current > 1) flags.add("AMBIGUOUS_SOURCE");
            if (current == 0) {
                if (Boolean.TRUE.equals(day.get("has_history"))) flags.add("STALE");
                else if (Boolean.TRUE.equals(day.get("expected"))
                        || exceptions.hasEvidence(employee, date, timezone.apply(date))) flags.add("NOT_CALCULATED");
            }
            if (!flags.isEmpty()) blocked.add(new DayBlockers(date, issues, List.copyOf(flags)));
        }
        return List.copyOf(blocked);
    }
}
