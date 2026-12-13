package com.uni.paylink.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Base of the integration tests: a real application context on a real PostgreSQL.
 *
 * <p>Flyway runs the migrations, Hibernate validates the entity mapping against them, and the
 * tests use the same wiring as production (no mocked repositories).
 */
@SpringBootTest
public abstract class DatabaseTest {

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", EmbeddedPostgresServer::jdbcUrl);
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "postgres");
    }
}
