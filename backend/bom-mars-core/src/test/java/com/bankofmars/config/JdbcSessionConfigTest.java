package com.bankofmars.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class JdbcSessionConfigTest {

    @Test
    void buildsSafeInitSql() {
        assertThat(JdbcSessionConfig.buildInitSql("3s", "5s"))
                .isEqualTo("SET lock_timeout = '3s'; SET statement_timeout = '5s';");
        assertThat(JdbcSessionConfig.buildInitSql("500ms", "1min"))
                .isEqualTo("SET lock_timeout = '500ms'; SET statement_timeout = '1min';");
    }

    @Test
    void rejectsInjectionAttempt() {
        assertThatThrownBy(() -> JdbcSessionConfig.buildInitSql("3s'; DROP TABLE accounts;--", "5s"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> JdbcSessionConfig.buildInitSql("3s", "invalid"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
