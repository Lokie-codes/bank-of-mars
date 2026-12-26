package com.bankofmars.config;

import com.zaxxer.hikari.HikariDataSource;
import java.util.regex.Pattern;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Applies bounded lock_timeout and statement_timeout on every HikariCP connection
 * so hot-row contention fails fast with 503 instead of piling up virtual threads (ADR-005).
 */
@Configuration
public class JdbcSessionConfig {

    private static final Pattern SAFE_PG_DURATION = Pattern.compile("^[0-9]{1,6}(ms|s|min)$");

    public static String buildInitSql(String lockTimeout, String statementTimeout) {
        validateDuration(lockTimeout, "lock_timeout");
        validateDuration(statementTimeout, "statement_timeout");
        return "SET lock_timeout = '" + lockTimeout + "'; SET statement_timeout = '" + statementTimeout + "';";
    }

    private static void validateDuration(String value, String settingName) {
        if (value == null || !SAFE_PG_DURATION.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    "Invalid PostgreSQL duration for " + settingName + ": '" + value + "' (expected e.g. 3s, 500ms)");
        }
    }

    @Bean
    public BeanPostProcessor hikariSessionTimeoutCustomizer(BomProperties properties) {
        String initSql = buildInitSql(properties.db().lockTimeout(), properties.db().statementTimeout());
        return new BeanPostProcessor() {
            @Override
            public Object postProcessBeforeInitialization(Object bean, String beanName) throws BeansException {
                if (bean instanceof HikariDataSource ds && (ds.getConnectionInitSql() == null || ds.getConnectionInitSql().isBlank())) {
                    ds.setConnectionInitSql(initSql);
                }
                return bean;
            }
        };
    }
}
