package com.bankofmars.support;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Shared Testcontainers helper giving integration tests direct access to both
 * non-owner {@code bom_app} and owner {@code mars_owner} JDBC clients.
 */
public abstract class BaseIntegrationTest {

    protected JdbcClient appJdbc() {
        return JdbcClient.create(PostgresTestContainer.appDataSource());
    }

    protected JdbcClient ownerJdbc() {
        return JdbcClient.create(PostgresTestContainer.ownerDataSource());
    }

    protected TransactionTemplate appTx() {
        return new TransactionTemplate(new DataSourceTransactionManager(PostgresTestContainer.appDataSource()));
    }

    protected TransactionTemplate ownerTx() {
        return new TransactionTemplate(new DataSourceTransactionManager(PostgresTestContainer.ownerDataSource()));
    }
}
