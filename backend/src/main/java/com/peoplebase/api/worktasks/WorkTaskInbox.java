package com.peoplebase.api.worktasks;

import com.peoplebase.api.attendance.service.MissingAttendanceQueryService;
import com.peoplebase.api.attendance.service.MissingAttendanceService;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.leave.service.LeaveQueryService;
import com.peoplebase.api.overtime.service.OvertimeManagementQuery;
import com.peoplebase.api.worktasks.WorkTask.Kind;
import java.text.Normalizer;
import java.time.Clock;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class WorkTaskInbox {
    private final AuthorizationService auth;
    private final EmployeeIdentityService calendar;
    private final Clock clock;
    private final MissingAttendanceQueryService attendance;
    private final LeaveQueryService leave;
    private final OvertimeManagementQuery overtime;

    public record Page(int pendingCount, int total, int page, int size, String timezone, List<WorkTask> items) {}

    public Page read(String username, Kind kind, String search, int page, int size) {
        var actor = auth.access(username).withoutSelfGrants();
        var supported = EnumSet.noneOf(Kind.class);
        if (actor.has("attendance.view") && actor.has(MissingAttendanceService.APPROVE)) supported.add(Kind.ATTENDANCE);
        if (actor.has("leave.view") && (actor.has("leave.approve_manager") || actor.has("leave.approve_hr")
                || actor.has("leave.reject"))) supported.add(Kind.LEAVE);
        if (actor.has("overtime.view") && actor.has("overtime.approve")) supported.add(Kind.OVERTIME);
        if (supported.isEmpty() || kind != null && !supported.contains(kind)) throw AuthorizationService.denied();

        var all = new ArrayList<WorkTask>();
        for (var source : supported) {
            all.addAll(switch (source) {
                case ATTENDANCE -> attendance.pendingApprovals(actor);
                case LEAVE -> leave.pendingApprovals(actor);
                case OVERTIME -> overtime.pendingApprovals(actor);
            });
        }
        String term = normalized(search);
        var matching = all.stream().filter(row -> kind == null || row.kind() == kind)
                .filter(row -> term.isEmpty() || matches(row, term))
                .sorted(Comparator.comparing(WorkTask::submittedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(WorkTask::requestId, Comparator.reverseOrder()).thenComparing(WorkTask::kind))
                .toList();
        int from = (int) Math.min((long) page * size, matching.size());
        int to = (int) Math.min((long) from + size, matching.size());
        return new Page(all.size(), matching.size(), page, size, calendar.businessDateContext(clock).timezone(),
                matching.subList(from, to));
    }

    private static boolean matches(WorkTask task, String term) {
        return normalized(task.reference()).contains(term)
                || normalized(task.employee().name()).contains(term)
                || normalized(task.employee().code()).contains(term);
    }

    private static String normalized(String value) {
        return Normalizer.normalize(Objects.toString(value, "").strip().toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").replace('đ', 'd');
    }
}
