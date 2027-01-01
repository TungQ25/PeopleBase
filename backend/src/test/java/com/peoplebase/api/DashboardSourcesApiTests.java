package com.peoplebase.api;

import com.peoplebase.api.auth.repository.UserAccountRepository;
import com.peoplebase.api.auth.security.*;
import com.peoplebase.api.organization.enums.ManagementLevel;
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
class DashboardSourcesApiTests extends ApiTestSupport {
    @Autowired UserAccountRepository accounts;
    @Autowired JwtProperties jwt;
    @DynamicPropertySource static void schema(DynamicPropertyRegistry p) {
        p.add("spring.flyway.schemas",()->"dashboard_sources_api");p.add("spring.flyway.default-schema",()->"dashboard_sources_api");
        p.add("spring.datasource.hikari.connection-init-sql",()->"set search_path to dashboard_sources_api,public");
        p.add("spring.jpa.properties.hibernate.default_schema",()->"dashboard_sources_api");
    }
    private String owner(){return new JwtTokenService(jwt).issue(accounts.findByUsernameIgnoreCase(OWNER).orElseThrow()).value();}
    @Test void accountSummaryIsNativeAndDoesNotDependOnTheRequestedPage()throws Exception {
        var r=call(get("/api/accounts?page=0&size=1"),owner(),null,200);
        assertThat(r.required("items")).hasSize(1);
        assertThat(r.required("summary").required("total").asLong()).isEqualTo(jdbc.queryForObject("select count(*) from user_accounts",Long.class));
        var next=call(get("/api/accounts?page=1&size=1"),owner(),null,200);
        assertThat(next.required("summary")).isEqualTo(r.required("summary"));
    }
    @Test void accountStatusDrilldownMatchesExactlyTheSummaryDefinition()throws Exception {
        var summary=call(get("/api/accounts?page=0&size=1"),owner(),null,200).required("summary");
        for(var status:java.util.Map.of("ACTIVE","active","PENDING_ACTIVATION","pendingActivation","LOCKED","locked").entrySet()) {
            var filtered=call(get("/api/accounts?status="+status.getKey()+"&page=0&size=1"),owner(),null,200);
            assertThat(filtered.required("total").asLong()).isEqualTo(summary.required(status.getValue()).asLong());
        }
    }
    @Test void roleActiveSummaryAndFilteredDirectoryHaveTheSameGrain()throws Exception {
        var r=call(get("/api/access/roles?page=0&size=1"),owner(),null,200);
        long expected=jdbc.queryForObject("select count(*) from roles where active",Long.class);
        assertThat(r.required("summary").required("active").asLong()).isEqualTo(expected);
        var filtered=call(get("/api/access/roles?active=true&page=0&size=1"),owner(),null,200);
        assertThat(filtered.required("roles").required("total").asLong()).isEqualTo(expected);
    }
    @Test void managementLevelWidgetCountsDefinitionsRatherThanEmployeesOrAccounts()throws Exception {
        var r=call(get("/api/access/levels"),owner(),null,200);
        assertThat(r.required("levels")).hasSize(ManagementLevel.values().length);
        assertThat(r.required("levels").valueStream().map(v->v.required("code").asString()).distinct().count()).isEqualTo(ManagementLevel.values().length);
    }
    @Test void missingGrantsAndAnonymousSessionsDoNotReceiveSummaryFields()throws Exception {
        String member=new JwtTokenService(jwt).issue(accounts.findById(101L).orElseThrow()).value();
        for(String path:java.util.List.of("/api/accounts?page=0&size=1","/api/access/roles?page=0&size=1","/api/access/levels")) {
            call(get(path),member,null,403);call(get(path),null,null,401);
        }
    }
}
