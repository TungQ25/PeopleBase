package com.peoplebase.api.worktasks;

import com.peoplebase.api.attendance.service.MissingAttendanceQueryService;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.auth.service.AuthorizationService.Grant;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import com.peoplebase.api.leave.service.LeaveQueryService;
import com.peoplebase.api.overtime.service.OvertimeManagementQuery;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import static com.peoplebase.api.auth.enums.DataScopeType.*;
import static com.peoplebase.api.worktasks.WorkTask.Kind.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("unit")
class WorkTaskInboxTests {
    private final AuthorizationService auth = mock(AuthorizationService.class);
    private final EmployeeIdentityService calendar = mock(EmployeeIdentityService.class);
    private final MissingAttendanceQueryService attendance = mock(MissingAttendanceQueryService.class);
    private final LeaveQueryService leave = mock(LeaveQueryService.class);
    private final OvertimeManagementQuery overtime = mock(OvertimeManagementQuery.class);
    private final Clock clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
    private final LocalDate day = LocalDate.of(2026, 12, 1);
    private final WorkTaskInbox inbox = new WorkTaskInbox(auth, calendar, clock, attendance, leave, overtime);

    private Access viewer(Grant... grants) {
        var actor = new Access(1L, 2L, false, day, null, null, null, null, List.of(), List.of(grants));
        when(auth.access("viewer")).thenReturn(actor);
        return actor.withoutSelfGrants();
    }

    @Test
    void selfDecisionCannotCompleteTeamReadEvenWithAnotherAuthorizedQueue() {
        viewer(new Grant("leave.view", TEAM, "team"), new Grant("leave.reject", SELF, "self"),
                new Grant("overtime.view", TEAM, "team"), new Grant("overtime.approve", TEAM, "team"));
        assertThatThrownBy(() -> inbox.read("viewer", LEAVE, null, 0, 10))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(attendance, leave, overtime);
    }

    @Test
    void searchAndPagingKeepPendingCountAndSortUndatedRequestsLast() {
        var actor = viewer(new Grant("leave.view", TEAM, "team"), new Grant("leave.reject", TEAM, "team"),
                new Grant("attendance.view", SELF, "self"));
        var person = new WorkTask.Person(4, "Đỗ An", null);
        var undated = new WorkTask(LEAVE, 9, "L9", person, "HR", null, day, day, null, null);
        var first = new WorkTask(LEAVE, 2, "L2", person, "HR", Instant.EPOCH, day, day, null, null);
        var second = new WorkTask(LEAVE, 1, "L1", person, "HR", Instant.EPOCH, day, day, null, null);
        when(leave.pendingApprovals(actor)).thenReturn(List.of(undated, second, first));
        when(calendar.businessDateContext(clock)).thenReturn(
                new EmployeeIdentityService.BusinessDateContext(1L, "Asia/Ho_Chi_Minh", day, clock.instant()));

        assertThat(inbox.read("viewer", null, " DO AN ", 0, 2).items()).containsExactly(first, second);
        assertThat(inbox.read("viewer", LEAVE, "do an", 1, 2).items()).containsExactly(undated);
        var filtered = inbox.read("viewer", LEAVE, "l1", 0, 2);
        assertThat(filtered.pendingCount()).isEqualTo(3);
        assertThat(filtered.total()).isOne();
        assertThat(filtered.items()).containsExactly(second);
        verifyNoInteractions(attendance, overtime);
    }
}
