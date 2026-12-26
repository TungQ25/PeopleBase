package com.peoplebase.api.attendance.service;

import com.peoplebase.api.employee.service.EmployeeIdentityService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.*;

@Tag("unit")
class AttendanceAutomationJobTests {
    private final Clock clock = Clock.fixed(Instant.parse("2032-02-29T00:00:00Z"), ZoneOffset.UTC);
    private final EmployeeIdentityService calendar = mock(EmployeeIdentityService.class);
    private final AttendanceAutomationService service = mock(AttendanceAutomationService.class);
    private final AttendanceAutomationJob job = new AttendanceAutomationJob(service, calendar, clock, "worker", 2);

    @Test
    void drainsDurableWorkEvenWhenDiscoveryFails() {
        var today = LocalDate.now(clock);
        when(calendar.businessDateContext(clock)).thenReturn(
                new EmployeeIdentityService.BusinessDateContext(1L, "UTC", today, clock.instant()));
        when(service.scan(today.minusDays(1), today.plusDays(1), "worker")).thenThrow(new IllegalStateException());
        job.tick();
        var order = inOrder(service);
        order.verify(service).scan(today.minusDays(1), today.plusDays(1), "worker");
        order.verify(service).drain(25, "worker");
    }

    @Test
    void calendarAndQueueFailuresDoNotPreventTheNextTick() {
        when(calendar.businessDateContext(clock)).thenThrow(new IllegalStateException());
        when(service.drain(25, "worker")).thenThrow(new IllegalStateException()).thenReturn(null);
        assertDoesNotThrow(job::tick);
        assertDoesNotThrow(job::tick);
        verify(service, times(2)).drain(25, "worker");
        verifyNoMoreInteractions(service);
    }
}
