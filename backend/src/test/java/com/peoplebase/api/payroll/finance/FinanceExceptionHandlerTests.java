package com.peoplebase.api.payroll.finance;

import java.sql.SQLException;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.orm.jpa.JpaSystemException;
import static org.assertj.core.api.Assertions.*;

@Tag("unit")
class FinanceExceptionHandlerTests {
    final FinanceExceptionHandler handler=new FinanceExceptionHandler();
    @Test void deferredConstraintAndSerializationFailuresReturnConflictWithoutLeakingSql(){
        for(String state:new String[]{"23514","23505","40001","40P01","55P03"}){
            var failure=new JpaSystemException(new RuntimeException("private source",new SQLException("private SQL",state)));
            var response=handler.transaction(failure,new MockHttpServletRequest("POST","/api/payroll-finance/adjustments"));
            assertThat(response.getStatusCode().value()).isEqualTo(409);
            assertThat(response.getBody().message()).doesNotContain("private","SQL",state);
        }
    }
    @Test void unknownCommitFailureRemainsServerErrorAndNeverClaimsSuccessfulReceipt(){
        var response=handler.transaction(new JpaSystemException(new RuntimeException("private evidence",new SQLException("private SQL","P0001"))),new MockHttpServletRequest());
        assertThat(response.getStatusCode().value()).isEqualTo(500);assertThat(response.getBody().message()).doesNotContain("private","SQL");
    }
}
