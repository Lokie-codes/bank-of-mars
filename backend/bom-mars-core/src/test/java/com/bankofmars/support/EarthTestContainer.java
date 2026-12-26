package com.bankofmars.support;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Companion singleton PostgreSQL 16 Testcontainer for {@code earth_correspondent}
 * used in dual-planet reconciliation and E2E tests.
 */
public final class EarthTestContainer {

    public static final String DB_NAME = "earth_correspondent";
    public static final String OWNER_USER = "earth_owner";
    public static final String OWNER_PASS = "earth_owner_test";
    public static final String APP_USER = "earth_app";
    public static final String APP_PASS = "earth_app_test";

    private static final PostgreSQLContainer<?> CONTAINER;
    private static final HikariDataSource OWNER_DS;
    private static final HikariDataSource APP_DS;

    static {
        CONTAINER = new PostgreSQLContainer<>("postgres:16-alpine")
                .withDatabaseName(DB_NAME)
                .withUsername(OWNER_USER)
                .withPassword(OWNER_PASS);
        CONTAINER.start();

        Path migrationDir = Path.of("../bom-earth-correspondent/src/main/resources/db/migration")
                .toAbsolutePath()
                .normalize();
        if (!Files.isDirectory(migrationDir)) {
            throw new IllegalStateException("Earth Flyway migration directory not found: " + migrationDir);
        }

        Flyway.configure()
                .dataSource(CONTAINER.getJdbcUrl(), OWNER_USER, OWNER_PASS)
                .locations("filesystem:" + migrationDir)
                .load()
                .migrate();

        OWNER_DS = createDataSource(OWNER_USER, OWNER_PASS, "earth-test-owner", 6, null);

        try (Connection c = OWNER_DS.getConnection(); Statement s = c.createStatement()) {
            s.execute("ALTER ROLE " + APP_USER + " WITH LOGIN PASSWORD '" + APP_PASS + "'");
        } catch (Exception e) {
            throw new IllegalStateException("Failed to configure earth_app role in Testcontainer", e);
        }

        APP_DS = createDataSource(
                APP_USER,
                APP_PASS,
                "earth-test-app",
                12,
                "SET lock_timeout = '3s'; SET statement_timeout = '5s';");
    }

    private EarthTestContainer() {}

    public static DataSource ownerDataSource() {
        return OWNER_DS;
    }

    public static DataSource appDataSource() {
        return APP_DS;
    }

    public static String jdbcUrl() {
        return CONTAINER.getJdbcUrl();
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
