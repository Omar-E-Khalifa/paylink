package com.uni.paylink.support;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * One PostgreSQL server for the whole test run, so the integration tests exercise the real schema
 * (Flyway V1, V2.1, V2.4) and the real constraints, including the append-only trigger.
 *
 * <p>No Docker is needed locally; CI may point {@code SPRING_DATASOURCE_URL} at its own service.
 */
public final class EmbeddedPostgresServer {

    private static EmbeddedPostgres server;
    private static String url;

    private EmbeddedPostgresServer() {
    }

    public static synchronized String jdbcUrl() {
        if (url == null) {
            try {
                server = EmbeddedPostgres.start();
                try (Connection connection = server.getPostgresDatabase().getConnection()) {
                    url = connection.getMetaData().getURL();
                }
                Runtime.getRuntime().addShutdownHook(new Thread(EmbeddedPostgresServer::stop));
            } catch (IOException exception) {
                throw new UncheckedIOException("Cannot start the embedded PostgreSQL", exception);
            } catch (SQLException exception) {
                throw new IllegalStateException("Cannot read the embedded PostgreSQL URL", exception);
            }
        }
        return url;
    }

    private static void stop() {
        if (server != null) {
            try {
                server.close();
            } catch (IOException ignored) {
                // The JVM is going away; a failed close must not mask the test result.
            }
        }
    }
}
