package com.peoplebase.api;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.*;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.*;
import org.springframework.test.context.jdbc.Sql;

/** A sealed payroll snapshot deliberately freezes a whole calendar range: isolate this fixture. */
@Tag("api")
@EnabledIfSystemProperty(named="api.test",matches="true")
@SpringBootTest
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@org.springframework.context.annotation.Import(KPINativeEvidenceApiTests.Time.class)
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@Sql(scripts="/kpi-native-fixture.sql",executionPhase=Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class KPINativePayrollCaptureApiTests {
 @Autowired ApplicationContext application;
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r){
  String schema="kpi_native_capture",url=ApiTestSupport.DATABASE+"?currentSchema="+schema+",public";
  r.add("spring.datasource.url",()->url);r.add("spring.flyway.url",()->url);r.add("spring.datasource.username",()->"er01_test");r.add("spring.flyway.user",()->"er01_test");r.add("spring.datasource.password",()->"");r.add("spring.flyway.password",()->"");
  r.add("spring.flyway.schemas",()->schema);r.add("spring.flyway.default-schema",()->schema);r.add("spring.jpa.properties.hibernate.default_schema",()->schema);
  r.add("app.bootstrap.admin.username",()->ApiTestSupport.OWNER);r.add("app.bootstrap.admin.password",()->ApiTestSupport.PASSWORD);
  String key=ApiTestSupport.key(),pii=ApiTestSupport.key(),rate=ApiTestSupport.key();r.add("app.security.jwt.secret",()->key);r.add("APP_EMPLOYEE_PII_KEY",()->pii);r.add("app.auth.rate-limit.secret",()->rate);r.add("app.auth.test-smtp-port",()->0);
 }
 @Test void nativeCaptureKeepsExactTrustedBonusAndFirstCutoff()throws Exception{
  var fixture=new KPINativeEvidenceApiTests();application.getAutowireCapableBeanFactory().autowireBean(fixture);
  fixture.setup();fixture.nativePayrollInputLockCapturesTrustedBonusAndPreservesFirstCutoffOnReopen();
 }
}
