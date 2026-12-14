package com.peoplebase.api.overtime.service;

import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.overtime.dto.OvertimePolicyDtos.Limits;
import com.peoplebase.api.overtime.service.OvertimeRequestSources.Source;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class OvertimeRequestLimits {
    private final JdbcTemplate jdbc;

    private record Range(LocalDate from, LocalDate to) {
        boolean includes(LocalDate date) { return !date.isBefore(from) && !date.isAfter(to); }
    }
    private record Cycle(int start, Integer end, int offset, LocalDate from, LocalDate to, String state) {}

    void validate(long employee, Long request, List<Source> lines, Limits limits) {
        var required = new LinkedHashMap<Range,Integer>();
        for (var line : lines) {
            LocalDate date = line.detail().workDate();
            if (required.containsKey(new Range(date,date))) continue;
            int daily = switch (line.context()) {
                case NORMAL_WORKING_DAY -> limits.normalDayMinutes();
                case SCHEDULED_DAY_OFF -> limits.scheduledDayOffMinutes();
                case HOLIDAY -> limits.holidayMinutes();
            };
            var monday = date.with(DayOfWeek.MONDAY);
            required.merge(new Range(date,date),daily,Math::min);
            required.merge(new Range(monday,monday.plusDays(6)),limits.weekMinutes(),Math::min);
            required.merge(new Range(date.withDayOfMonth(1),YearMonth.from(date).atEndOfMonth()),
                    limits.calendarMonthMinutes(),Math::min);
            required.merge(new Range(date.withDayOfYear(1),date.withDayOfYear(date.lengthOfYear())),
                    limits.yearMinutes(),Math::min);
            required.merge(period(line.schedule(),date),limits.attendanceCycleMinutes(),Math::min);
        }
        for (var entry : required.entrySet()) {
            var range = entry.getKey();
            var total = jdbc.queryForObject("""
                    select coalesce(sum(extract(epoch from upper(active_window)-lower(active_window))),0)
                    from overtime_request_details where employee_id=? and request_id<>? and blocks_overlap
                      and work_date between ? and ?
                    """,BigDecimal.class,employee,request,range.from(),range.to());
            for (var line : lines) {
                var d = line.detail();
                if (range.includes(d.workDate())) {
                    var zone = ZoneId.of(line.timezone());
                    var span = Duration.between(d.workDate().atTime(d.startTime()).atZone(zone),
                            d.workDate().atTime(d.endTime()).atZone(zone));
                    total = total.add(BigDecimal.valueOf(span.toNanos(),9));
                }
            }
            if (total.compareTo(BigDecimal.valueOf(entry.getValue()*60L))>0)
                throw new ConflictException("Vượt hạn mức OT từ "+range.from()+" đến "+range.to()+".");
        }
    }

    // Open periods are not required. Without a materialized period, use only an unambiguous cycle definition.
    private Range period(long schedule, LocalDate date) {
        var rows = jdbc.query("""
                select c.start_day,c.end_day,c.end_month_offset,p.start_date,p.end_date,p.state
                from attendance_cycle_schedules cs join attendance_cycles c on c.id=cs.cycle_id
                left join attendance_periods p on p.cycle_id=c.id and p.period_span @> cast(? as date)
                where cs.schedule_id=? and cs.effective_period @> cast(? as date) for share of cs,c
                """,(r,n) -> new Cycle(r.getInt(1),r.getObject(2,Integer.class),r.getInt(3),
                r.getObject(4,LocalDate.class),r.getObject(5,LocalDate.class),r.getString(6)),date,schedule,date);
        if (rows.size()!=1) throw new ConflictException("Thiếu cấu hình kỳ công để đối chiếu giới hạn OT.");
        var cycle = rows.getFirst();
        if ("FINALIZED".equals(cycle.state())) throw new ConflictException("Kỳ công đã chốt. Cần mở lại trước khi gửi OT.");
        if (cycle.from()!=null) return new Range(cycle.from(),cycle.to());
        var candidates = new ArrayList<Range>();
        var month = YearMonth.from(date);
        for (var anchor : List.of(month.minusMonths(1),month)) {
            var endMonth = anchor.plusMonths(cycle.offset());
            if (cycle.start()>anchor.lengthOfMonth() || cycle.end()!=null && cycle.end()>endMonth.lengthOfMonth()) continue;
            var range = new Range(anchor.atDay(cycle.start()),
                    cycle.end()==null ? endMonth.atEndOfMonth() : endMonth.atDay(cycle.end()));
            if (range.includes(date)) candidates.add(range);
        }
        if (candidates.size()!=1) throw new ConflictException("Không xác định được duy nhất một kỳ công cho ngày OT.");
        return candidates.getFirst();
    }
}
