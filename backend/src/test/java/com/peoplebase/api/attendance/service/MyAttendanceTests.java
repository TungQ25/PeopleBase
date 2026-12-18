package com.peoplebase.api.attendance.service;

import com.peoplebase.api.attendance.dto.MyAttendanceDtos.*;
import com.peoplebase.api.attendance.dto.MyAttendanceDtos;
import com.peoplebase.api.attendance.dto.AttendanceReadDtos.*;
import com.peoplebase.api.attendance.dto.ScheduleReconciliationDtos.Result;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("legacy")
class MyAttendanceTests {
    @Test void unavailableDaysAreNotZeroAndStaleRunsDoNotContribute() {
        var day = day("STALE", List.of(result("ATTENDED", "COMPLETE", true, true, "14400")));
        var summary = MyAttendanceDtos.summarize(List.of(day));
        assertThat(summary.unavailableDays()).isEqualTo(1);
        assertThat(summary.attendedShifts()).isNull();
        assertThat(summary.normalWorkingSeconds()).isNull();
    }
    @Test void violationsCountEachShiftOnceAndIncompleteDurationRemainsUnknown() {
        var summary = MyAttendanceDtos.summarize(List.of(day("CALCULATED", List.of(
                result("ATTENDED", "COMPLETE", true, true, "12600"),
                result(null, "INCOMPLETE", false, false, null)))));
        assertThat(summary.attendedShifts()).isEqualTo(1);
        assertThat(summary.violationShifts()).isEqualTo(1);
        assertThat(summary.incompleteShifts()).isEqualTo(1);
        assertThat(summary.normalWorkingSeconds()).isNull();
    }
    @Test void durationsUseEngineNormalSecondsAndKeepPrecision() {
        var summary = MyAttendanceDtos.summarize(List.of(day("CALCULATED", List.of(
                result("ATTENDED", "COMPLETE", false, false, "100.125"),
                result("ATTENDED", "COMPLETE", false, false, "200.375")))));
        assertThat(summary.normalWorkingSeconds()).isEqualByComparingTo("300.500");
        assertThat(summary.attendedShifts()).isEqualTo(2);
    }
    @Test void unlinkedPrincipalCannotReadAnyEmployeeData() {
        var auth = mock(AuthorizationService.class); var jdbc = mock(JdbcTemplate.class);
        when(auth.access("owner")).thenReturn(new Access(1L,null,true,LocalDate.of(2026,12,14),null,null,null,null,List.of(),List.of()));
        var service = new MyAttendanceService(auth,mock(EmployeeIdentityService.class),mock(ScheduledShiftPreviewService.class),mock(AttendanceReadService.class),jdbc,Clock.systemUTC());
        assertThatThrownBy(() -> service.overview(null,null,"owner")).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(jdbc);
    }
    private Result result(String presence,String completion,boolean late,boolean early,String seconds) {
        return new Result("MORNING_SHIFT",1L,"REQUIRED",completion,presence,null,null,null,null,null,null,null,late,early,seconds==null?null:new BigDecimal(seconds));
    }
    private Day day(String status,List<Result> results) {
        var date=LocalDate.of(2026,12,14);
        var calculation=new CalculationVersion(SourceType.BASE,1L,null,0,2L,date,1,1L,"Asia/Ho_Chi_Minh",1L,1L,1L,"Test",Instant.EPOCH,Instant.EPOCH,true,List.of(),results,List.of(),List.of());
        return new Day(date,"Test",date,null,List.of(),List.of(),List.of(),new DayResult(date,1L,"Asia/Ho_Chi_Minh",status,null,calculation,null,List.of()),"CONFIGURED_PATTERN");
    }
}
