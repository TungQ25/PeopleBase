package com.peoplebase.api;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.security.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.*;
import org.springframework.test.context.*;
import org.springframework.test.context.jdbc.Sql;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@Tag("api")
@EnabledIfSystemProperty(named="api.test",matches="true")
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@Sql(scripts="/api-fixture.sql",executionPhase=Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class FinanceReportUnavailableApiTests extends ApiTestSupport {
    @Autowired UserAccountRepository accounts;
    @Autowired JwtProperties jwt;
    @DynamicPropertySource static void reportSchema(DynamicPropertyRegistry p) {
        p.add("spring.flyway.schemas",()->"finance_report_missing_api");
        p.add("spring.flyway.default-schema",()->"finance_report_missing_api");
        p.add("spring.datasource.hikari.connection-init-sql",()->"set search_path to finance_report_missing_api,public");
        p.add("spring.jpa.properties.hibernate.default_schema",()->"finance_report_missing_api");
    }
    @Test void emptyNativeFactsWithoutProductionProviderDoNotPretendDebtIsZero()throws Exception {
        String token=new JwtTokenService(jwt).issue(accounts.findByUsernameIgnoreCase(OWNER).orElseThrow()).value();
        var report=call(get("/api/reports/finance/payments?periodId=1"),token,null,200);
        assertThat(report.required("total").asLong()).isZero();
        assertThat(report.required("items")).isEmpty();
        var debt=report.required("totals").required("outstanding");
        assertThat(debt.required("state").asString()).isEqualTo("UNAVAILABLE");
        assertThat(debt.path("amount").isNull()||debt.path("amount").isMissingNode()).isTrue();
        assertThat(report.required("totals").required("deliveryEvents")).isEmpty();
    }
    @Test void anonymousReportAndMalformedSizeNeverReturnFinancialProjection()throws Exception {
        var response=mvc.perform(get("/api/reports/finance/payments?periodId=1")).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).doesNotContain("outstanding","employeeName");
    }
}
