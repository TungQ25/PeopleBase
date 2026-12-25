package com.peoplebase.api.reports;

import com.peoplebase.api.auth.enums.DataScopeType;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.*;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.leave.dto.LeaveQueryDtos.*;
import com.peoplebase.api.leave.dto.LeaveRequestDtos.*;
import com.peoplebase.api.leave.service.LeaveQueryService;
import com.peoplebase.api.overtime.dto.OvertimeQueryDtos.Detail;
import com.peoplebase.api.reports.WorkReportService.*;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("unit")
class WorkReportTests {
    final LocalDate day = LocalDate.of(2031,2,1);
    final Clock clock = Clock.fixed(Instant.parse("2031-02-02T00:00:00Z"),ZoneOffset.UTC);
    final AuthorizationService auth = mock(AuthorizationService.class);
    final LeaveQueryService leave = mock(LeaveQueryService.class);
    final WorkReportService reports = new WorkReportService(auth,leave,null,clock);

    void grant(DataScopeType scope) {
        var actor = mock(Access.class);
        when(actor.grants()).thenReturn(List.of(new Grant("leave.view",scope,"fixture")));
        when(auth.access("viewer")).thenReturn(actor);
    }

    @Test void deniesSelfOnlyAndOversizedRanges() {
        grant(DataScopeType.SELF);
        assertThrows(AccessDeniedException.class,()->reports.leave(1,day,day,"viewer"));
        assertThrows(BusinessRuleException.class,()->reports.leave(1,day,day.plusDays(31),"viewer"));
        verifyNoInteractions(leave);
    }

    @Test void acceptsExactly31DaysAcrossLeapDayButRejectsReversedDates() {
        grant(DataScopeType.TEAM);
        var from = LocalDate.of(2028, 2, 1);
        var to = LocalDate.of(2028, 3, 2);
        var filter = new Filter(from, to, null, null, null, 100);
        when(leave.list(1, filter, "viewer")).thenReturn(new Page(List.of(), null));

        var report = reports.leave(1, from, to, "viewer");
        assertEquals(new Window(1, from, to, clock.instant()), report.window());
        assertTrue(report.requests().isEmpty());
        assertEquals(0, report.effectiveSlots());
        assertThrows(BusinessRuleException.class, () -> reports.leave(1, to, from, "viewer"));
        verify(leave).list(1, filter, "viewer");
        verifyNoMoreInteractions(leave);
    }

    @Test void includesBothEndpointsAndOnlyEffectiveSlotsAcrossPages() {
        grant(DataScopeType.TEAM);
        var end=day.plusDays(1);
        for(long i=2;i>0;i--) {
            var r=new Summary(i,"L"+i,Type.ANNUAL_LEAVE,"APPROVED",1,day,end,BigDecimal.ONE);
            var slots=List.of(new Shift(day,Unit.MORNING_SHIFT,1),new Shift(end,Unit.AFTERNOON_SHIFT,2),
                    new Shift(end.plusDays(1),Unit.MORNING_SHIFT,3));
            when(leave.list(1,new Filter(day,end,null,null,i==2?null:2L,100),"viewer"))
                    .thenReturn(new Page(List.of(r),i==2?2L:null));
            when(leave.detail(1,i,"viewer")).thenReturn(new History(r,"",slots,List.of(),List.of(),List.of(),
                    i==2?slots:List.of(),false,List.of(),List.of(),null,"Asia/Ho_Chi_Minh",null,null,null,null,List.of(),List.of(),List.of()));
        }
        var result=reports.leave(1,day,end,"viewer");
        assertEquals(new Window(1,day,end,clock.instant()),result.window());
        assertEquals(2,result.requests().size());
        assertEquals(2,result.effectiveSlots());
        assertTrue(result.requests().getLast().effective().isEmpty());
    }

    @Test void absentAndStaleConfirmationsAreNotZero() {
        var detail=mock(Detail.class);
        when(detail.requestedSeconds()).thenReturn(new BigDecimal("7200"));
        when(detail.approvedSeconds()).thenReturn(new BigDecimal("3600"));
        when(detail.confirmedSeconds()).thenReturn(BigDecimal.TEN);
        when(detail.currentVersion()).thenReturn(2);
        when(detail.confirmationId()).thenReturn(4L);
        var valid=WorkReportService.hours(detail);
        when(detail.stale()).thenReturn(true);
        var stale=WorkReportService.hours(detail);
        assertNull(stale.confirmedSeconds());
        var window=new Window(1,day,day,clock.instant());
        var empty=WorkReportService.summarize(window,List.of());
        assertNull(empty.confirmedSeconds());
        assertNull(empty.approvedSeconds());
        var row=new OvertimeRow("OT",2,"APPROVED",List.of(stale,valid));
        var report=WorkReportService.summarize(window,List.of(row));
        assertEquals(new BigDecimal("14400"),report.requestedSeconds());
        assertEquals(new BigDecimal("7200"),report.approvedSeconds());
        assertEquals(BigDecimal.TEN,row.confirmedSeconds());
        assertEquals(BigDecimal.TEN,report.confirmedSeconds());
        assertEquals(1,report.otherLines());
        when(detail.stale()).thenReturn(false);
        when(detail.confirmedSeconds()).thenReturn(BigDecimal.ZERO);
        var zero=new OvertimeRow("ZERO",1,"COMPLETED",List.of(WorkReportService.hours(detail)));
        var zeroReport=WorkReportService.summarize(window,List.of(zero));
        assertEquals(BigDecimal.ZERO,zeroReport.confirmedSeconds());
        assertEquals(1,zeroReport.confirmedLines());
    }
}
