package com.peoplebase.api.attendance.service;

import static com.peoplebase.api.attendance.service.AttendanceReadService.PROTECTED;
import static com.peoplebase.api.attendance.service.AttendanceReadService.VIEW;

import com.peoplebase.api.attendance.dto.AttendanceOverviewDtos.*;
import com.peoplebase.api.attendance.dto.AttendanceReadDtos.Page;
import com.peoplebase.api.attendance.enums.AttendanceSlot;
import com.peoplebase.api.attendance.repository.AttendanceExceptionReadRepository;
import com.peoplebase.api.attendance.repository.AttendanceExceptionReadRepository.DailyIssue;
import com.peoplebase.api.attendance.repository.AttendanceOverviewRepository;
import com.peoplebase.api.attendance.repository.AttendanceOverviewRepository.Slot;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.employee.repository.EmployeeRepository;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import java.sql.Timestamp;
import java.text.Normalizer;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class AttendanceOverviewService {
    private final AuthorizationService authorization;
    private final EmployeeRepository employees;
    private final EmployeeIdentityService calendar;
    private final AttendanceOverviewRepository overview;
    private final AttendanceExceptionReadRepository exceptions;
    private final Clock clock;

    public Page<EmployeeRef> manualTargets(LocalDate date, String search, int page, int size, String username) {
        var actor = authorization.access(username).withoutSelfGrants();
        if (!actor.has(VIEW) || !actor.has(ManualAttendanceService.ENTRY)) throw AuthorizationService.denied();
        if (date == null || date.getYear() < 1 || date.getYear() > 9999 || page < 0 || size < 1 || size > 100
                || (search != null && search.length() > 160)) throw new BusinessRuleException("Ngày công hoặc bộ lọc không hợp lệ.");
        var scope = authorization.employeeScope(actor,VIEW,PROTECTED)
                .and(authorization.employeeScope(actor,VIEW,PROTECTED,date))
                .and(authorization.employeeScope(actor,ManualAttendanceService.ENTRY,ManualAttendanceService.PROTECTED,date));
        var ids = employees.findAll(scope).stream().map(e -> e.getId())
                .filter(id -> !Objects.equals(id,actor.employeeId())).toList();
        var term = normalize(search == null ? "" : search.strip());
        var people = ids.isEmpty() ? List.<EmployeeRef>of() : overview.employees(Map.of("day",date,"employees",ids)).stream()
                .filter(e -> normalize(e.name()).contains(term) || normalize(e.code()).contains(term)).toList();
        int first = (int)Math.min((long)page * size,people.size());
        return new Page<>(page,size,people.size(),people.subList(first,Math.min(first+size,people.size())));
    }

    public Overview daily(LocalDate workDate, Long departmentId, String search, AttendanceSlot slot,
                          Completion completion, Presence presence, IssueStatus issue, int page, int size, String username) {
        var actor = authorization.access(username).withoutSelfGrants();
        if (!actor.has(VIEW)) throw AuthorizationService.denied();
        if (page < 0 || size < 1 || size > 100 || (departmentId != null && departmentId <= 0)
                || (search != null && search.length() > 160) || (workDate != null && (workDate.getYear() < 1 || workDate.getYear() > 9999)))
            throw new BusinessRuleException("Ngày công, bộ lọc hoặc phân trang không hợp lệ.");

        var time = calendar.businessDateContext(clock);
        var date = workDate == null ? time.date() : workDate;
        var scope = authorization.employeeScope(actor, VIEW, PROTECTED);
        if (!date.equals(actor.date())) scope = scope.and(authorization.employeeScope(actor, VIEW, PROTECTED, date));
        var ids = employees.findAll(scope).stream().map(e -> e.getId()).toList();
        var people = ids.isEmpty() ? List.<EmployeeRef>of() : overview.employees(Map.of("day",date,"employees",ids));
        var departments = people.stream().filter(e -> e.departmentId() != null)
                .map(e -> new Department(e.departmentId(),e.departmentName())).distinct()
                .sorted(Comparator.comparing(Department::name).thenComparingLong(Department::id)).toList();
        var term = normalize(search == null ? "" : search.strip());
        var selected = new LinkedHashMap<Long, EmployeeRef>();
        for (var employee : people)
            if ((departmentId == null || departmentId.equals(employee.departmentId()))
                    && (normalize(employee.name()).contains(term) || normalize(employee.code()).contains(term)))
                selected.put(employee.id(),employee);
        if (selected.isEmpty())
            return new Overview(date,time.date(),time.timezone(),new Summary(0,0,0L,0L,0L,0),departments,new Page<>(page,size,0,List.of()));

        Map<String, Object> args = Map.of("day",date,"employees",selected.keySet(),"now",Timestamp.from(time.checkedAt()));
        var issues = exceptions.dailyIssues(args).stream().collect(Collectors.groupingBy(DailyIssue::employeeId));
        long blockers = issues.values().stream().flatMap(Collection::stream).filter(AttendanceOverviewService::blocking).count();
        var shifts = overview.shifts(args);
        if (shifts.stream().map(s -> Map.entry(s.employeeId(),s.slot())).distinct().count() != shifts.size())
            throw new ConflictException("Có nhiều nguồn cho cùng một ca công; cần đối soát.");
        var rows = shifts.stream().map(s -> row(s,selected.get(s.employeeId()),issues.getOrDefault(s.employeeId(),List.of())))
                .sorted(Comparator.comparing((ShiftRow r) -> r.employee().name()).thenComparing(r -> r.employee().code())
                        .thenComparing(r -> r.slot() != AttendanceSlot.MORNING_SHIFT)).toList();
        long calculated = rows.stream().filter(r -> r.completion() != Completion.UNAVAILABLE).count();
        boolean unknown = calculated == 0 && !rows.isEmpty();
        var summary = new Summary(rows.size(),calculated,
                unknown ? null : rows.stream().filter(r -> r.presence() == Presence.ATTENDED).count(),
                unknown ? null : rows.stream().filter(r -> r.completion() == Completion.INCOMPLETE).count(),
                unknown ? null : rows.stream().filter(r -> r.presence() == Presence.EXCUSED_LEAVE).count(),blockers);
        var filtered = rows.stream().filter(r -> (slot == null || slot == r.slot())
                && (completion == null || completion == r.completion()) && (presence == null || presence == r.presence())
                && (issue == null || issue == r.issueStatus())).toList();
        int first = (int)Math.min((long)page * size,filtered.size());
        int last = Math.min(first + size,filtered.size());
        return new Overview(date,time.date(),time.timezone(),summary,departments,
                new Page<>(page,size,filtered.size(),filtered.subList(first,last)));
    }

    private ShiftRow row(Slot s, EmployeeRef employee, List<DailyIssue> dayIssues) {
        var related = dayIssues.stream().filter(i -> i.slot() == null || i.slot().equals(s.slot().name())).toList();
        IssueStatus status = IssueStatus.NONE;
        if (related.stream().anyMatch(AttendanceOverviewService::blocking)) status = IssueStatus.BLOCKING;
        else if (related.stream().anyMatch(i -> "OPEN".equals(i.state()))) status = IssueStatus.OPEN;
        else if (related.stream().anyMatch(i -> "RESOLVED".equals(i.state()))) status = IssueStatus.RESOLVED;
        return new ShiftRow(employee,s.slot(),s.timezone(),s.in(),s.out(),s.completion(),s.presence(),status,
                s.late(),s.early(),s.source());
    }

    private static boolean blocking(DailyIssue issue) {
        return issue.blocking() && "OPEN".equals(issue.state());
    }

    private static String normalize(String text) {
        return Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").replace('đ','d');
    }
}
