package com.peoplebase.api.attendance.repository;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Internal evidence only. Payroll owns authorization, coverage selection and capture-time locking. */
@Repository
@RequiredArgsConstructor
public class AttendancePayrollSource {
    private final JdbcTemplate jdbc;

    public record Day(long employeeId, LocalDate workDate, long periodId, long periodVersionId, int versionNo,
                      long scheduleId, Long baseRunId, Long correctedRunId, BigDecimal normalWorkingSeconds) {}

    // One statement for the whole pay window, even across different attendance cycles.
    @Transactional(readOnly = true)
    public List<Day> read(long employee, LocalDate from, LocalDate to) {
        if (employee <= 0 || from == null || to == null || to.isBefore(from)
                || !YearMonth.from(from).equals(YearMonth.from(to)))
            throw new BusinessRuleException("Cần nhân viên và khoảng ngày hợp lệ trong cùng tháng lương.");
        var days = jdbc.query("""
                select d.employee_id,d.work_date,p.id,v.id,v.version_no,d.schedule_id,d.base_run_id,d.corrected_run_id,
                       coalesce(w.seconds,0)
                from attendance_finalized_days d
                join attendance_period_versions v on v.id=d.period_version_id and v.sealed
                join attendance_periods p on p.id=v.period_id and p.state='FINALIZED'
                    and p.current_finalized_version_no=v.version_no and p.period_span @> d.work_date
                cross join lateral (
                    select sum(r.normal_working_seconds) seconds from (
                        select normal_working_seconds from attendance_calculation_results where run_id=d.base_run_id
                        union all
                        select normal_working_seconds from schedule_source_reconciliation_results
                        where run_id=d.corrected_run_id
                    ) r
                ) w
                where d.employee_id=? and d.work_date between ? and ?
                order by d.work_date
                """, (rs, i) -> new Day(rs.getLong(1), rs.getObject(2, LocalDate.class), rs.getLong(3),
                rs.getLong(4), rs.getInt(5), rs.getLong(6), rs.getObject(7, Long.class),
                rs.getObject(8, Long.class), rs.getBigDecimal(9)), employee, from, to);
        if (days.size() != to.toEpochDay() - from.toEpochDay() + 1)
            throw incomplete();
        for (int i = 0; i < days.size(); i++)
            if (!days.get(i).workDate().equals(from.plusDays(i))) throw incomplete();
        return List.copyOf(days);
    }

    private static ConflictException incomplete() {
        return new ConflictException("Thiếu hoặc trùng nguồn ngày công FINALIZED trong khoảng tính lương.");
    }
}
