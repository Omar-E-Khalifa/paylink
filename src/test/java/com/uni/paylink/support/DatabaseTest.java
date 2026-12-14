package com.uni.paylink.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Base of the integration tests: a real application context on a real PostgreSQL.
 *
 * <p>Flyway runs the migrations, Hibernate validates the entity mapping against them, and the
 * tests use the same wiring as production (no mocked repositories).
 *
 * <p>CI provides its own PostgreSQL through {@code SPRING_DATASOURCE_URL}. The embedded server is
 * started only when that variable (or the matching system property, for local runs) is blank, so
 * CI never downloads or launches a second database.
 */
@SpringBootTest
public abstract class DatabaseTest {

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        if (!hasExternalDatasource()) {
            registry.add("spring.datasource.url", EmbeddedPostgresServer::jdbcUrl);
            registry.add("spring.datasource.username", () -> "postgres");
            registry.add("spring.datasource.password", () -> "postgres");
        }
    }

    private static boolean hasExternalDatasource() {
        return present(System.getenv("SPRING_DATASOURCE_URL"))
                || present(System.getProperty("spring.datasource.url"));
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }
}
