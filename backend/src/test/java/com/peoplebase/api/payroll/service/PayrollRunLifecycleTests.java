package com.peoplebase.api.payroll.service;

import static org.assertj.core.api.Assertions.*;
import static com.peoplebase.api.payroll.service.PayrollRunLifecycle.Operation.*;
import com.peoplebase.api.payroll.dto.PayrollRunDtos.*;
import com.peoplebase.api.common.exception.ConflictException;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("unit")
class PayrollRunLifecycleTests {
    private Period period(String state) { return new Period(1,state,4,"INPUT_LOCKED".equals(state)?null:10L,null,2L,3,1); }
    private Run run(String state,int workflow) { return new Run(10,1,2,3,state,workflow,"M01/1",7,Instant.EPOCH,null,null,null,null,
            BigDecimal.TEN,BigDecimal.ZERO,BigDecimal.TEN,true,false,true); }

    @Test void recalculationRequiresTheCurrentRunAndItsExactSnapshot() {
        for (String status : new String[]{"CALCULATED", "IN_REVIEW"}) {
            var current = run(status, 1);
            PayrollRunLifecycle.require(RECALCULATE, period(status), current, 4, 3, 1);
            var replaced = new Period(1, status, 4, 11L, null, 2L, 3, 1);
            var changedSource = new Period(1, status, 4, 10L, null, 5L, 3, 1);
            assertThatThrownBy(() -> PayrollRunLifecycle.require(RECALCULATE, replaced, current, 4, 3, 1))
                    .isInstanceOf(ConflictException.class);
            assertThatThrownBy(() -> PayrollRunLifecycle.require(RECALCULATE, changedSource, current, 4, 3, 1))
                    .isInstanceOf(ConflictException.class);
            assertThatThrownBy(() -> PayrollRunLifecycle.require(RECALCULATE, period(status), current, 4, 3, 2))
                    .isInstanceOf(ConflictException.class);
        }
    }

    @Test void requiresExactVersionsAndNeverAdoptsLegacyRun() {
        PayrollRunLifecycle.require(EXECUTE,period("INPUT_LOCKED"),null,4,3,null);
        PayrollRunLifecycle.require(REVIEW,period("CALCULATED"),run("CALCULATED",1),4,3,1);
        assertThatThrownBy(()->PayrollRunLifecycle.require(REVIEW,period("CALCULATED"),run("CALCULATED",0),4,3,1)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->PayrollRunLifecycle.require(REVIEW,period("CALCULATED"),run("CALCULATED",1),3,3,1)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->PayrollRunLifecycle.require(REVIEW,period("CALCULATED"),run("CALCULATED",1),4,2,1)).isInstanceOf(ConflictException.class);
    }
    @Test void rejectsSkippedReviewAndFinalOrSupersededRuns() {
        PayrollRunLifecycle.require(APPROVE,period("IN_REVIEW"),run("IN_REVIEW",1),4,3,1);
        PayrollRunLifecycle.require(REJECT,period("IN_REVIEW"),run("IN_REVIEW",1),4,3,1);
        for(String state:new String[]{"CALCULATED","APPROVED","SUPERSEDED"})
            assertThatThrownBy(()->PayrollRunLifecycle.require(APPROVE,period(state),run(state,1),4,3,1)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(()->PayrollRunLifecycle.require(RECALCULATE,period("APPROVED"),run("APPROVED",1),4,3,1)).isInstanceOf(ConflictException.class);
    }
}
