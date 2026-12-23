package com.peoplebase.api.overtime.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.auth.service.WorkflowGrantResolver;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.overtime.dto.OvertimePolicyDtos.Limits;
import com.peoplebase.api.overtime.dto.OvertimeRequestDtos.Detail;
import com.peoplebase.api.overtime.enums.OvertimeDayContext;
import com.peoplebase.api.overtime.service.OvertimeRequestSources.Source;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;

@Tag("unit")
class OvertimeRequestLimitsTests {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final OvertimeRequestLimits validator = new OvertimeRequestLimits(jdbc);
    private final LocalDate monday = LocalDate.of(2029, 1, 1);
    private final Limits limits = new Limits(120, 240, 300, 360, 1200, 1800, 12000, null);

    private Source line(int hour, int seconds) {
        var start = LocalTime.of(hour, 0);
        return new Source(new Detail(monday, start, start.plusSeconds(seconds)), 1, 2,
                OvertimeDayContext.NORMAL_WORKING_DAY, null, 1, "Asia/Ho_Chi_Minh",
                3, LocalTime.of(18, 0), LocalTime.of(22, 0), null);
    }

    private void period(String state) throws Exception {
        var row = mock(ResultSet.class);
        when(row.getObject(4, LocalDate.class)).thenReturn(monday.minusDays(6));
        when(row.getObject(5, LocalDate.class)).thenReturn(monday.plusDays(24));
        when(row.getString(6)).thenReturn(state);
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<?>>any(), eq(monday), eq(2L), eq(monday)))
                .thenAnswer(call -> List.of(call.<RowMapper<?>>getArgument(1).mapRow(row, 0)));
        when(jdbc.queryForObject(anyString(), eq(BigDecimal.class), eq(4L), eq(5L),
                any(LocalDate.class), any(LocalDate.class))).thenReturn(BigDecimal.ZERO);
    }

    @Test
    void sameDayLinesShareTheCapWithoutRoundingDownExtraSeconds() throws Exception {
        period("OPEN");
        validator.validate(4L, 5L, List.of(line(18, 3600), line(19, 3600)), limits);
        assertThatThrownBy(() -> validator.validate(4L, 5L, List.of(line(18, 3600), line(19, 3601)), limits))
                .isInstanceOf(ConflictException.class).hasMessageContaining("Vượt hạn mức");
    }

    @Test
    void existingMondayToSundayUsageCountsAgainstTheWeekLimit() throws Exception {
        period("OPEN");
        when(jdbc.queryForObject(anyString(), eq(BigDecimal.class), eq(4L), eq(5L),
                eq(monday), eq(monday.plusDays(6)))).thenReturn(BigDecimal.valueOf(300 * 60));
        validator.validate(4L, 5L, List.of(line(18, 3600)), limits);
        assertThatThrownBy(() -> validator.validate(4L, 5L, List.of(line(18, 3601)), limits))
                .isInstanceOf(ConflictException.class).hasMessageContaining("2029-01-07");
    }

    @Test
    void finalizedPeriodBlocksEvenAShortRequest() throws Exception {
        period("FINALIZED");
        assertThatThrownBy(() -> validator.validate(4L, 5L, List.of(line(18, 900)), limits))
                .isInstanceOf(ConflictException.class).hasMessageContaining("đã chốt");
    }

    @ParameterizedTest
    @CsvSource({"101,202", "102,201"})
    void neitherRequesterNorBeneficiaryCanReview(long requester, long employee) {
        var grants = mock(WorkflowGrantResolver.class);
        var authority = new OvertimeApprovalAuthority(mock(AuthorizationService.class), jdbc, grants);
        var actor = new AuthorizationService.Access(101L, 201L, false, monday, null,
                null, null, null, List.of(), List.of());
        assertThatThrownBy(() -> authority.review(actor, employee, requester, List.of(monday)))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(grants, jdbc);
    }
}
