package com.peoplebase.api.reports;

import com.peoplebase.api.auth.enums.DataScopeType;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.leave.dto.LeaveQueryDtos.Filter;
import com.peoplebase.api.leave.service.LeaveQueryService;
import com.peoplebase.api.overtime.dto.OvertimeQueryDtos.Detail;
import com.peoplebase.api.overtime.service.OvertimeQueryService;
import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
public class WorkReportService {
    private final AuthorizationService auth;
    private final LeaveQueryService leave;
    private final OvertimeQueryService overtime;

    public record Slot(LocalDate date, String unit) {}
    public record LeaveRow(String code, long version, String status, String type, List<Slot> requested, List<Slot> effective) {}
    public record LeaveReport(List<LeaveRow> requests, int effectiveSlots) {}
    public record Hours(LocalDate date, LocalTime requestedStart, LocalTime requestedEnd,
            LocalTime approvedStart, LocalTime approvedEnd, Integer confirmationVersion, String status,
            BigDecimal confirmedSeconds, String outcome, boolean needsReview) {}
    public record OvertimeRow(String code, long version, String status, List<Hours> details) {}
    public record OvertimeReport(List<OvertimeRow> requests, BigDecimal confirmedSeconds, int confirmedLines, int otherLines) {}

    private void check(long employee, LocalDate from, LocalDate to, String permission, String username) {
        if (employee < 1 || from.getYear()<1 || to.getYear()>9999 || from.isAfter(to) || ChronoUnit.DAYS.between(from,to)>=31)
            throw new BusinessRuleException("Chọn nhân viên và khoảng từ 1 đến 31 ngày.");
        if (auth.access(username).grants().stream().noneMatch(g -> g.permission().equals(permission) && g.scope()!=DataScopeType.SELF))
            throw AuthorizationService.denied();
    }

    public LeaveReport leave(long employee, LocalDate from, LocalDate to, String username) {
        check(employee,from,to,"leave.view",username);
        var rows = new ArrayList<LeaveRow>();
        Long cursor = null;
        do {
            var page = leave.list(employee,new Filter(from,to,null,null,cursor,100),username);
            for (var r : page.items()) {
                var history = leave.detail(employee,r.id(),username);
                var requested = history.shifts().stream().filter(s -> within(s.date(),from,to))
                        .map(s -> new Slot(s.date(),s.unit().name())).toList();
                var effective = history.effectiveShifts().stream().filter(s -> within(s.date(),from,to))
                        .map(s -> new Slot(s.date(),s.unit().name())).toList();
                rows.add(new LeaveRow(r.requestCode(),r.version(),r.status(),r.leaveType().name(),requested,effective));
            }
            cursor = page.nextBeforeId();
        } while (cursor!=null);
        return new LeaveReport(rows,rows.stream().mapToInt(r -> r.effective().size()).sum());
    }

    public OvertimeReport overtime(long employee, LocalDate from, LocalDate to, String username) {
        check(employee,from,to,"overtime.view",username);
        var rows = new ArrayList<OvertimeRow>();
        Long cursor = null;
        do {
            var page = overtime.list(employee,from,to,null,cursor,100,username);
            for (var r : page.items()) {
                var lines = overtime.request(employee,r.id(),username).details().stream()
                        .filter(d -> within(d.workDate(),from,to)).map(WorkReportService::hours).toList();
                rows.add(new OvertimeRow(r.requestCode(),r.version(),r.status(),lines));
            }
            cursor = page.nextBeforeId();
        } while (cursor!=null);
        return summarize(rows);
    }

    static boolean within(LocalDate date, LocalDate from, LocalDate to) {
        return !date.isBefore(from) && !date.isAfter(to);
    }

    static Hours hours(Detail d) {
        boolean review = d.stale() || d.resignationConflict();
        return new Hours(d.workDate(),d.requestedStart(),d.requestedEnd(),d.approvedStart(),d.approvedEnd(),
                d.currentVersion(),d.confirmationStatus(),review || d.currentVersion()==null || d.confirmationId()==null
                ? null : d.confirmedSeconds(),d.effectiveType(),review);
    }

    static OvertimeReport summarize(List<OvertimeRow> rows) {
        var lines = rows.stream().flatMap(r -> r.details().stream()).toList();
        var confirmed = lines.stream().map(Hours::confirmedSeconds).filter(Objects::nonNull).toList();
        return new OvertimeReport(rows,confirmed.stream().reduce(BigDecimal::add).orElse(null),
                confirmed.size(),lines.size()-confirmed.size());
    }
}
