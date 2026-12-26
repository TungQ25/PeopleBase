package com.peoplebase.api.reports;

import com.peoplebase.api.common.web.GlobalExceptionHandler;
import java.time.LocalDate;
import java.util.Locale;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("unit")
class WorkReportControllerTests {
    private final WorkReportService reports = mock(WorkReportService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new WorkReportController(reports))
            .setControllerAdvice(new GlobalExceptionHandler()).build();

    private MockHttpServletRequestBuilder report(String type, String from, String to) {
        return get("/api/reports/employees/12/{type}", type)
                // A localized short date can have ISO shape but use SMART date resolution.
                .locale(Locale.CANADA_FRENCH)
                .principal(new TestingAuthenticationToken("viewer", null))
                .param("from", from).param("to", to);
    }

    @ParameterizedTest
    @CsvSource({
            "leave,    2032-02-30, 2032-02-29",
            "leave,    2032-02-29, 2032-02-31",
            "overtime, 2032-02-30, 2032-02-29",
            "overtime, 2032-02-29, 2032-02-31",
            "leave,    2031-02-29, 2031-03-01",
            "overtime, 2032-04-01, 2032-04-31"
    })
    void rejectsImpossibleDatesBeforeQueryingReports(String type, String from, String to) throws Exception {
        mvc.perform(report(type, from, to)).andExpect(status().isBadRequest());
        verifyNoInteractions(reports);
    }

    @ParameterizedTest
    @ValueSource(strings = {"leave", "overtime"})
    void preservesLeapDay(String type) throws Exception {
        LocalDate leapDay = LocalDate.of(2032, 2, 29);
        mvc.perform(report(type, "2032-02-29", "2032-03-01")).andExpect(status().isOk());
        if (type.equals("leave")) {
            verify(reports).leave(12, leapDay, leapDay.plusDays(1), "viewer");
        } else {
            verify(reports).overtime(12, leapDay, leapDay.plusDays(1), "viewer");
        }
    }
}
