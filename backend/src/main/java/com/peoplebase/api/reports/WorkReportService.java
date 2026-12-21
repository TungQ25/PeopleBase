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
import java.util.function.Function;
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
    private final Clock clock;

    public record Window(long employeeId,LocalDate from,LocalDate to,Instant observedAt) {}
    public record Slot(LocalDate date, String unit) {}
    public record LeaveRow(String code, long version, String status, String type, List<Slot> requested, List<Slot> effective) {}
    public record LeaveReport(Window window,List<LeaveRow> requests,int effectiveSlots) {}
    public record Hours(LocalDate date, LocalTime requestedStart, LocalTime requestedEnd,
            LocalTime approvedStart, LocalTime approvedEnd, Integer confirmationVersion, String status,
            BigDecimal confirmedSeconds, String outcome, boolean needsReview,
            BigDecimal requestedSeconds,BigDecimal approvedSeconds) {}
    public record OvertimeRow(String code,long version,String status,List<Hours> details,
                              BigDecimal requestedSeconds,BigDecimal approvedSeconds,BigDecimal confirmedSeconds) {
        public OvertimeRow(String code,long version,String status,List<Hours> details) {
            this(code,version,status,details,total(details,Hours::requestedSeconds),
                    total(details,Hours::approvedSeconds),total(details,Hours::confirmedSeconds));
        }
    }
    public record OvertimeReport(Window window,List<OvertimeRow> requests,BigDecimal confirmedSeconds,int confirmedLines,
                                 int otherLines,BigDecimal requestedSeconds,BigDecimal approvedSeconds) {}

    private void check(long employee, LocalDate from, LocalDate to, String permission, String username) {
        if (employee < 1 || from.getYear()<1 || to.getYear()>9999 || from.isAfter(to) || ChronoUnit.DAYS.between(from,to)>=31)
            throw new BusinessRuleException("Chọn nhân viên và khoảng từ 1 đến 31 ngày.");
        if (auth.access(username).grants().stream().noneMatch(g -> g.permission().equals(permission) && g.scope()!=DataScopeType.SELF))
            throw AuthorizationService.denied();
    }

    public LeaveReport leave(long employee, LocalDate from, LocalDate to, String username) {
        check(employee,from,to,"leave.view",username);
        var window=new Window(employee,from,to,clock.instant());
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
        return new LeaveReport(window,rows,rows.stream().mapToInt(r -> r.effective().size()).sum());
    }

    public OvertimeReport overtime(long employee, LocalDate from, LocalDate to, String username) {
        check(employee,from,to,"overtime.view",username);
        var window=new Window(employee,from,to,clock.instant());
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
        return summarize(window,rows);
    }

    static boolean within(LocalDate date, LocalDate from, LocalDate to) {
        return !date.isBefore(from) && !date.isAfter(to);
    }

    static Hours hours(Detail d) {
        boolean review = d.stale() || d.resignationConflict();
        return new Hours(d.workDate(),d.requestedStart(),d.requestedEnd(),d.approvedStart(),d.approvedEnd(),
                d.currentVersion(),d.confirmationStatus(),review || d.currentVersion()==null || d.confirmationId()==null
                ? null : d.confirmedSeconds(),d.effectiveType(),review,d.requestedSeconds(),d.approvedSeconds());
    }

    static OvertimeReport summarize(Window window,List<OvertimeRow> rows) {
        var lines = rows.stream().flatMap(r -> r.details().stream()).toList();
        var confirmed = (int)lines.stream().filter(line -> line.confirmedSeconds()!=null).count();
        return new OvertimeReport(window,rows,total(rows,OvertimeRow::confirmedSeconds),confirmed,lines.size()-confirmed,
                total(rows,OvertimeRow::requestedSeconds),total(rows,OvertimeRow::approvedSeconds));
    }

    private static <T> BigDecimal total(List<T> rows,Function<T,BigDecimal> duration) {
        return rows.stream().map(duration).filter(Objects::nonNull).reduce(BigDecimal::add).orElse(null);
    }
}
