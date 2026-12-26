package com.bankofmars.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

class PostgresTestContainerIT extends BaseIntegrationTest {

    @Test
    void migratesMarsAndEnforcesBomAppImmutability() {
        Integer tableCount = ownerJdbc()
                .sql("SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public'")
                .query(Integer.class)
                .single();
        assertThat(tableCount).isGreaterThanOrEqualTo(29);

        assertThatThrownBy(() -> appJdbc()
                .sql("TRUNCATE TABLE ledger_entries")
                .update())
                .isInstanceOf(DataAccessException.class);

        assertThatThrownBy(() -> appJdbc()
                .sql("DELETE FROM audit_log")
                .update())
                .isInstanceOf(DataAccessException.class);
    }
}
