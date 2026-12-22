package com.peoplebase.api;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.ActiveProfiles;

@Tag("integration")
@TestPropertySource("classpath:h2-integration.properties")
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:peoplebase-context;MODE=PostgreSQL")
@ActiveProfiles("test")
@Tag("h2")
class PeoplebaseApiApplicationTests {

    @Test
    void contextLoads() {
    }

}
