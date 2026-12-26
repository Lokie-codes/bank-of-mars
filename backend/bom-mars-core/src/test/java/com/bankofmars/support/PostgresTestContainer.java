package com.bankofmars.support;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.Statement;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Singleton reusable PostgreSQL 16 Testcontainer for {@code bank_of_mars}.
 * Runs Flyway V1+V2 as owner ({@code mars_owner}) and exposes an app DataSource
 * connected as non-owner {@code bom_app} with bounded timeouts so tests genuinely
 * verify immutability triggers and REVOKE privileges.
 */
public final class PostgresTestContainer {

    public static final String DB_NAME = "bank_of_mars";
    public static final String OWNER_USER = "mars_owner";
    public static final String OWNER_PASS = "mars_owner_test";
    public static final String APP_USER = "bom_app";
    public static final String APP_PASS = "bom_app_test";

    private static final PostgreSQLContainer<?> CONTAINER;
    private static final HikariDataSource OWNER_DS;
    private static final HikariDataSource APP_DS;

    static {
        CONTAINER = new PostgreSQLContainer<>("postgres:16-alpine")
                .withDatabaseName(DB_NAME)
                .withUsername(OWNER_USER)
                .withPassword(OWNER_PASS);
        CONTAINER.start();

        java.nio.file.Path migrationDir = java.nio.file.Path.of("src/main/resources/db/migration")
                .toAbsolutePath()
                .normalize();
        String location = java.nio.file.Files.isDirectory(migrationDir)
                ? "filesystem:" + migrationDir
                : "classpath:db/migration";

        Flyway.configure()
                .dataSource(CONTAINER.getJdbcUrl(), OWNER_USER, OWNER_PASS)
                .locations(location)
                .load()
                .migrate();

        OWNER_DS = createDataSource(OWNER_USER, OWNER_PASS, "mars-test-owner", 8, null);

        try (Connection c = OWNER_DS.getConnection(); Statement s = c.createStatement()) {
            s.execute("ALTER ROLE " + APP_USER + " WITH LOGIN PASSWORD '" + APP_PASS + "'");
        } catch (Exception e) {
            throw new IllegalStateException("Failed to configure non-owner bom_app role in Testcontainer", e);
        }

        APP_DS = createDataSource(
                APP_USER,
                APP_PASS,
                "mars-test-app",
                20,
                "SET lock_timeout = '3s'; SET statement_timeout = '5s';");
    }

    private PostgresTestContainer() {}

    public static PostgreSQLContainer<?> container() {
        return CONTAINER;
    }

    public static DataSource ownerDataSource() {
        return OWNER_DS;
    }

    public static DataSource appDataSource() {
        return APP_DS;
    }

    public static String jdbcUrl() {
        return CONTAINER.getJdbcUrl();
    }

    public static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", CONTAINER::getJdbcUrl);
        registry.add("spring.datasource.username", () -> APP_USER);
        registry.add("spring.datasource.password", () -> APP_PASS);
        registry.add("spring.flyway.url", CONTAINER::getJdbcUrl);
        registry.add("spring.flyway.user", () -> OWNER_USER);
        registry.add("spring.flyway.password", () -> OWNER_PASS);
        registry.add("spring.flyway.enabled", () -> "true");
    }

    private static HikariDataSource createDataSource(
            String user, String pass, String poolName, int maxPool, String initSql) {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(CONTAINER.getJdbcUrl());
        cfg.setUsername(user);
        cfg.setPassword(pass);
        cfg.setPoolName(poolName);
        cfg.setMaximumPoolSize(maxPool);
        cfg.setMinimumIdle(1);
        cfg.setConnectionTimeout(3000);
        if (initSql != null) {
            cfg.setConnectionInitSql(initSql);
        }
        return new HikariDataSource(cfg);
    }
}
