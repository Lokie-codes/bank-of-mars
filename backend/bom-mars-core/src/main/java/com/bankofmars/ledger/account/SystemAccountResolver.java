package com.bankofmars.ledger.account;

import com.bankofmars.config.BomProperties;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Resolves system Chart-of-Accounts rows with optional ADR-005 hot-row sharding
 * ({@code bom.ledger.system-account-shards = 1 | 16}) for FEE_INCOME,
 * EARTH_CLEARING_OUT, and EARTH_CLEARING_IN.
 */
@Component
public class SystemAccountResolver {

    private final JdbcClient jdbc;
    private final int shards;

    public SystemAccountResolver(JdbcClient jdbc, BomProperties properties) {
        this.jdbc = jdbc;
        this.shards = properties.ledger().systemAccountShards();
    }

    public int shardCount() {
        return shards;
    }

    public UUID resolveSystemAccountId(String type, String currency) {
        return jdbc.sql("""
                        SELECT id FROM accounts
                        WHERE user_id IS NULL AND type = :type AND currency = :currency
                        ORDER BY account_number ASC
                        LIMIT 1
                        """)
                .param("type", type)
                .param("currency", currency)
                .query(UUID.class)
                .single();
    }

    /**
     * Resolves a potentially sharded hot system account deterministically by transferId.
     * When shards=16 and shard accounts exist (e.g. {@code UNI-SYS-FEE-INCOME-01..16}),
     * spreads write locks across 16 rows; gracefully falls back to the unsharded base row.
     */
    public UUID resolveShardedAccountId(String baseAccountNumberPrefix, String type, String currency, UUID partitionKey) {
        if (shards == 16 && partitionKey != null) {
            int bucket = Math.floorMod(partitionKey.hashCode(), 16) + 1;
            String candidate = String.format("%s-%02d", baseAccountNumberPrefix, bucket);
            var maybeId = jdbc.sql("SELECT id FROM accounts WHERE account_number = :num AND currency = :currency")
                    .param("num", candidate)
                    .param("currency", currency)
                    .query(UUID.class)
                    .optional();
            if (maybeId.isPresent()) {
                return maybeId.get();
            }
        }
        return resolveSystemAccountId(type, currency);
    }

    public long sumSystemBalanceByType(String type, String currency) {
        Long sum = jdbc.sql("""
                        SELECT COALESCE(SUM(balance_minor), 0)
                        FROM accounts
                        WHERE user_id IS NULL AND type = :type AND currency = :currency
                        """)
                .param("type", type)
                .param("currency", currency)
                .query(Long.class)
                .single();
        return sum == null ? 0L : sum;
    }
}
