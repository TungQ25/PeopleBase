package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.ScheduleReconciliationDtos.*;
import com.peoplebase.api.attendance.dto.ScheduledShiftPreviewDtos.*;
import com.peoplebase.api.common.exception.ConflictException;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/** Shared matching/calculation rules for base schedules and corrected sources. */
@Component
public class AttendanceCalculationEngine {
    public record Input(
            Long id, Long revision, String type, Instant at, boolean voided, boolean excluded) {}

    public List<Match> match(List<Input> logs, DayPreview day, String cover) {
        ZoneId zone = ZoneId.of(day.settings().timezone());
        List<Match> matches = new ArrayList<>();
        for (var l : logs) {
            String status;
            String slot = null;
            if (l.voided()) status = "VOIDED";
            else if (l.excluded()) status = "EXCLUDED";
            else if (!l.at().atZone(zone).toLocalDate().equals(day.workDate()))
                status = "OUT_OF_DAY";
            else if (cover != null || day.candidates().isEmpty()) status = "UNSCHEDULED_ATTENDANCE";
            else {
                var candidates =
                        day.candidates().stream()
                                .filter(
                                        c -> {
                                            var r = c.revision();
                                            var from =
                                                    l.type().equals("CHECK_IN")
                                                            ? r.checkinFrom()
                                                            : r.checkoutFrom();
                                            var to =
                                                    l.type().equals("CHECK_IN")
                                                            ? r.checkinTo()
                                                            : r.checkoutTo();
                                            return !l.at().isBefore(
                                                                    instant(
                                                                            day.workDate(),
                                                                            from,
                                                                            zone))
                                                    && !l.at().isAfter(
                                                                    instant(
                                                                            day.workDate(),
                                                                            to,
                                                                            zone));
                                        })
                                .toList();
                if (candidates.size() > 1)
                    throw new ConflictException("Matching window có ambiguity; không tự chọn ca.");
                status = candidates.isEmpty() ? "UNMATCHED" : "MATCHED";
                if (!candidates.isEmpty()) slot = candidates.getFirst().slot().name();
            }
            matches.add(new Match(l.id(), l.revision(), l.type(), l.at(), status, slot));
        }
        return List.copyOf(matches);
    }

    public List<Result> calculate(DayPreview day, List<Match> matches, String cover) {
        ZoneId zone = ZoneId.of(day.settings().timezone());
        List<Result> results = new ArrayList<>();
        for (int i = 0; i < day.candidates().size(); i++)
            for (int j = i + 1; j < day.candidates().size(); j++) {
                var a = day.candidates().get(i).revision();
                var b = day.candidates().get(j).revision();
                if (a.startTime().isBefore(b.endTime()) && b.startTime().isBefore(a.endTime()))
                    throw new ConflictException(
                            "Khung làm việc của các ca chồng lấn; cần sửa nguồn trước khi tính phút"
                                    + " bình thường.");
            }
        for (var c : day.candidates()) {
            var in =
                    matches.stream()
                            .filter(
                                    m ->
                                            c.slot().name().equals(m.slot())
                                                    && m.eventType().equals("CHECK_IN"))
                            .min(Comparator.comparing(Match::eventAt).thenComparing(Match::logId))
                            .orElse(null);
            var out =
                    matches.stream()
                            .filter(
                                    m ->
                                            c.slot().name().equals(m.slot())
                                                    && m.eventType().equals("CHECK_OUT"))
                            .max(Comparator.comparing(Match::eventAt).thenComparing(Match::logId))
                            .orElse(null);
            if (in != null && out != null && in.eventAt().isAfter(out.eventAt()))
                throw new ConflictException(
                        "CHECK_OUT trước CHECK_IN; cần correction evidence trước khi tính lại.");
            var r = c.revision();
            Instant start = instant(day.workDate(), r.startTime(), zone),
                    end = instant(day.workDate(), r.endTime(), zone);
            BigDecimal late = in == null ? BigDecimal.ZERO : seconds(start, in.eventAt());
            BigDecimal early = out == null ? BigDecimal.ZERO : seconds(out.eventAt(), end);
            BigDecimal normal = BigDecimal.ZERO;
            if (in != null && out != null)
                normal =
                        seconds(
                                in.eventAt().isAfter(start) ? in.eventAt() : start,
                                out.eventAt().isBefore(end) ? out.eventAt() : end);
            String completion =
                    in == null && out == null
                            ? "NO_ATTENDANCE"
                            : in != null && out != null ? "COMPLETE" : "INCOMPLETE";
            results.add(
                    new Result(
                            c.slot().name(),
                            r.id(),
                            cover == null ? "REQUIRED" : "NOT_REQUIRED",
                            completion,
                            cover != null
                                    ? "NOT_REQUIRED"
                                    : completion.equals("COMPLETE")
                                            ? "ATTENDED"
                                            : completion.equals("INCOMPLETE")
                                                    ? "INCOMPLETE"
                                                    : "ABSENT",
                            cover,
                            in == null ? null : in.logId(),
                            out == null ? null : out.logId(),
                            in == null ? null : in.eventAt(),
                            out == null ? null : out.eventAt(),
                            late,
                            early,
                            cover == null
                                    && late.compareTo(
                                                    BigDecimal.valueOf(r.lateGraceMinutes() * 60L))
                                            > 0,
                            cover == null
                                    && early.compareTo(
                                                    BigDecimal.valueOf(r.earlyGraceMinutes() * 60L))
                                            > 0,
                            normal));
        }
        return List.copyOf(results);
    }

    static Instant instant(LocalDate d, LocalTime t, ZoneId z) {
        var local = LocalDateTime.of(d, t);
        var offsets = z.getRules().getValidOffsets(local);
        if (offsets.size() != 1)
            throw new ConflictException(
                    "Giờ ca rơi vào timezone gap/overlap; cần cấu hình rõ trước đối soát.");
        return local.toInstant(offsets.getFirst());
    }

    private static BigDecimal seconds(Instant from, Instant to) {
        return to.isAfter(from)
                ? BigDecimal.valueOf(Duration.between(from, to).toNanos(), 9)
                : BigDecimal.ZERO;
    }
}
