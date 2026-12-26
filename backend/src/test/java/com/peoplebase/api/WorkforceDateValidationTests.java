package com.peoplebase.api;

import com.peoplebase.api.attendance.controller.ScheduleCorrectionController;
import com.peoplebase.api.attendance.dto.ScheduleReconciliationDtos.ReconcileRequest;
import com.peoplebase.api.attendance.service.ScheduleSourceCorrectionService;
import com.peoplebase.api.attendance.service.ScheduleSourceHistoryService;
import com.peoplebase.api.attendance.service.ScheduleSourceReconciliationService;
import com.peoplebase.api.common.web.GlobalExceptionHandler;
import com.peoplebase.api.leave.controller.PersonalLeaveController;
import com.peoplebase.api.leave.service.LeaveQueryService;
import com.peoplebase.api.leave.service.PersonalLeaveService;
import com.peoplebase.api.overtime.controller.OvertimeQueryController;
import com.peoplebase.api.overtime.service.OvertimeQueryService;
import com.peoplebase.api.payroll.controller.WorkCreditPolicyController;
import com.peoplebase.api.payroll.service.WorkCreditPolicyService;
import java.time.LocalDate;
import java.util.Locale;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("unit")
class WorkforceDateValidationTests {
    private static final String CORRECTIONS = "/api/attendance/employees/12/scheduled-shifts/corrections";
    private static final String POLICIES = "/api/payroll/work-credit-policies";
    private final ScheduleSourceReconciliationService reconciliation = mock(ScheduleSourceReconciliationService.class);
    private final PersonalLeaveService leave = mock(PersonalLeaveService.class);
    private final OvertimeQueryService overtime = mock(OvertimeQueryService.class);
    private final WorkCreditPolicyService policies = mock(WorkCreditPolicyService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(
            new ScheduleCorrectionController(mock(ScheduleSourceCorrectionService.class),
                    mock(ScheduleSourceHistoryService.class), reconciliation),
            new PersonalLeaveController(leave, mock(LeaveQueryService.class)),
            new OvertimeQueryController(overtime),
            new WorkCreditPolicyController(policies))
            .setControllerAdvice(new GlobalExceptionHandler())
            // The localized short format looks like ISO but can normalize impossible dates.
            .defaultRequest(get("/").locale(Locale.CANADA_FRENCH)
                    .principal(new TestingAuthenticationToken("viewer", null)))
            .build();

    @ParameterizedTest
    @CsvSource({
            "/api/me/leave, yearStart, 2031-02-29",
            "/api/overtime/employees/12/requests, from, 2032-02-30",
            "/api/overtime/employees/12/requests, to, 2032-04-31",
            POLICIES + ", effectiveOn, 2032-02-31"
    })
    void rejectsImpossibleFilterDates(String path, String parameter, String value) throws Exception {
        mvc.perform(get(path).param(parameter, value)).andExpect(status().isBadRequest());
        verifyNoInteractions(leave, overtime, policies);
    }

    @Test
    void omittedFilterRemainsOptional() throws Exception {
        mvc.perform(get(POLICIES)).andExpect(status().isOk());
        verify(policies).list(null, "viewer");
    }

    private MockHttpServletRequestBuilder reconcile() {
        return post(CORRECTIONS + "/reconcile").contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedCorrectionId\":7,\"reason\":\"Review\"}");
    }

    @Test
    void invalidOrMissingWorkDateCannotReachReconciliation() throws Exception {
        mvc.perform(reconcile().param("workDate", "2032-02-30")).andExpect(status().isBadRequest());
        mvc.perform(reconcile()).andExpect(status().isBadRequest());
        verifyNoInteractions(reconciliation);
    }

    @Test
    void reconciliationReceivesExactLeapDay() throws Exception {
        mvc.perform(reconcile().param("workDate", "2032-02-29")).andExpect(status().isOk());
        verify(reconciliation).reconcile(12L, LocalDate.of(2032, 2, 29), new ReconcileRequest(7L, "Review"), "viewer");
    }
}
