package com.peoplebase.api.leave.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.leave.dto.LeavePolicyDtos.Close;
import com.peoplebase.api.leave.dto.LeavePolicyDtos.PolicyCreate;
import com.peoplebase.api.leave.entity.LeavePolicy;
import com.peoplebase.api.leave.entity.LeaveType;
import com.peoplebase.api.leave.repository.LeavePolicyAssignmentRepository;
import com.peoplebase.api.leave.repository.LeavePolicyRepository;
import com.peoplebase.api.leave.repository.LeaveTypeRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

@Tag("unit")
class LeavePolicyServiceTests {
    private final LocalDate start = LocalDate.of(2028, 2, 29);
    private final LeavePolicyGuard guard = mock(LeavePolicyGuard.class);
    private final LeavePolicyRepository policies = mock(LeavePolicyRepository.class);
    private final LeavePolicyAssignmentRepository assignments = mock(LeavePolicyAssignmentRepository.class);
    private final LeavePolicyService service = new LeavePolicyService(guard, mock(LeaveTypeRepository.class),
            policies, assignments, mock(EntityManager.class));

    @ParameterizedTest
    @CsvSource({"0.5,0", "1.25,0", "2.5,0", "1.5,0.25"})
    void invalidAccrualOrCarryLimitIsRejectedWithoutRounding(String monthly, String carry) {
        var type = new LeaveType();
        type.setStatus(LeaveType.Status.ACTIVE);
        var command = new LeavePolicyGuard.Command("hr", null, null, type, null, start, LeavePolicyGuard.POLICY, null);
        when(guard.begin("hr", LeavePolicyGuard.ANNUAL, null, start)).thenReturn(command);
        var input = new PolicyCreate("ANNUAL", "Annual", start, new BigDecimal(monthly), new BigDecimal(carry), "New policy");
        assertThatThrownBy(() -> service.create(input, "hr")).isInstanceOf(BusinessRuleException.class);
        verify(policies, never()).saveAndFlush(any());
    }

    @Test
    void closingRequiresANonEmptyIntervalCoveringAllAssignments() {
        var policy = new LeavePolicy();
        ReflectionTestUtils.setField(policy, "id", 1L);
        policy.setRevisionNo(1);
        policy.setEffectiveFrom(start);
        when(policies.findById(1L)).thenReturn(Optional.of(policy));
        var end = start.plusDays(1);
        when(assignments.extendsBeyond(1L, end)).thenReturn(true);
        assertThatThrownBy(() -> service.close(1L, new Close(start, "Close"), "hr"))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.close(1L, new Close(end, "Close"), "hr"))
                .isInstanceOf(ConflictException.class);
        assertThat(policy.getEffectiveTo()).isNull();
        var validEnd = end.plusDays(1);
        assertThat(service.close(1L, new Close(validEnd, "Close"), "hr").effectiveTo()).isEqualTo(validEnd);
        assertThatThrownBy(() -> service.close(1L, new Close(validEnd.plusDays(1), "Extend"), "hr"))
                .isInstanceOf(ConflictException.class);
        assertThat(policy.getEffectiveTo()).isEqualTo(validEnd);
    }
}
