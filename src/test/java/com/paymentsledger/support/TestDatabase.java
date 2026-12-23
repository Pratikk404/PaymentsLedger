package com.paymentsledger.support;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;

public final class TestDatabase {

    private static final String URL;
    private static final String USER;
    private static final String PASSWORD;

    private static PostgreSQLContainer<?> container;
    private static EmbeddedPostgres embedded;

    static {
        boolean dockerAvailable = false;
        try {
            dockerAvailable = DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable ignored) {
            dockerAvailable = false;
        }

        String url;
        String user;
        String password;
        if (dockerAvailable) {
            container = new PostgreSQLContainer<>("postgres:16-alpine");
            container.start();
            url = container.getJdbcUrl();
            user = container.getUsername();
            password = container.getPassword();
        } else {
            try {
                embedded = EmbeddedPostgres.builder().start();
                url = embedded.getJdbcUrl("postgres", "postgres");
                user = "postgres";
                password = "postgres";
            } catch (Exception e) {
                throw new ExceptionInInitializerError(e);
            }
        }
        URL = url;
        USER = user;
        PASSWORD = password;

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                if (container != null) {
                    container.stop();
                }
                if (embedded != null) {
                    embedded.close();
                }
            } catch (Exception ignored) {
                // Best effort cleanup on JVM exit.
            }
        }));
    }

    private TestDatabase() {
    }

    public static void register(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> URL);
        registry.add("spring.datasource.username", () -> USER);
        registry.add("spring.datasource.password", () -> PASSWORD);
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "32");
    }

    public static String backendName() {
        return container != null ? "Testcontainers PostgreSQL" : "embedded PostgreSQL";
    }
}
