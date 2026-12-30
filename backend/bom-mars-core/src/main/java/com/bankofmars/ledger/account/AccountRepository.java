package com.bankofmars.ledger.account;

import com.bankofmars.shared.domain.Currency;
import com.bankofmars.shared.domain.NormalSide;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class AccountRepository {

    public record AccountRecord(
            UUID id,
            UUID userId,
            String accountNumber,
            String type,
            String accountClass,
            NormalSide normalSide,
            Currency currency,
            String status,
            boolean allowNegative,
            long balanceMinor,
            long version,
            Instant createdAt
    ) {}

    public record FundingInstrumentRecord(
            UUID id,
            UUID userId,
            String kind,
            String externalRefHash,
            String maskedDisplay,
            Currency currency,
            String status
    ) {}

    private final JdbcClient jdbc;

    public AccountRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<AccountRecord> findById(UUID id) {
        return jdbc.sql("""
                        SELECT id, user_id, account_number, type, account_class, normal_side,
                               currency, status, allow_negative, balance_minor, version, created_at
                        FROM accounts
                        WHERE id = :id
                        """)
                .param("id", id)
                .query(AccountRepository::mapAccount)
                .optional();
    }

    public List<AccountRecord> findByUserId(UUID userId, int limit) {
        return findByUserId(userId, null, null, limit);
    }

    public List<AccountRecord> findByUserId(UUID userId, Instant afterCreatedAt, UUID afterId, int limit) {
        if (afterCreatedAt != null && afterId != null) {
            return jdbc.sql("""
                            SELECT id, user_id, account_number, type, account_class, normal_side,
                                   currency, status, allow_negative, balance_minor, version, created_at
                            FROM accounts
                            WHERE user_id = :uid
                              AND (created_at, id) > (:afterTs, :afterId)
                            ORDER BY created_at ASC, id ASC
                            LIMIT :limit
                            """)
                    .param("uid", userId)
                    .param("afterTs", Timestamp.from(afterCreatedAt))
                    .param("afterId", afterId)
                    .param("limit", limit)
                    .query(AccountRepository::mapAccount)
                    .list();
        }
        return jdbc.sql("""
                        SELECT id, user_id, account_number, type, account_class, normal_side,
                               currency, status, allow_negative, balance_minor, version, created_at
                        FROM accounts
                        WHERE user_id = :uid
                        ORDER BY created_at ASC, id ASC
                        LIMIT :limit
                        """)
                .param("uid", userId)
                .param("limit", limit)
                .query(AccountRepository::mapAccount)
                .list();
    }

    public AccountRecord insertCustomerAccount(
            UUID id, UUID userId, String accountNumber, String type, Currency currency, Instant now) {
        jdbc.sql("""
                        INSERT INTO accounts (
                            id, user_id, account_number, type, account_class, normal_side,
                            currency, status, allow_negative, balance_minor, version, created_at, updated_at
                        ) VALUES (
                            :id, :uid, :num, :type, 'LIABILITY', 'CREDIT',
                            :curr, 'ACTIVE', FALSE, 0, 0, :now, :now
                        )
                        """)
                .param("id", id)
                .param("uid", userId)
                .param("num", accountNumber)
                .param("type", type)
                .param("curr", currency.name())
                .param("now", Timestamp.from(now))
                .update();
        return findById(id).orElseThrow();
    }

    public List<FundingInstrumentRecord> findFundingInstrumentsByUser(UUID userId) {
        return jdbc.sql("""
                        SELECT id, user_id, kind, external_ref_hash, masked_display, currency, status
                        FROM funding_instruments
                        WHERE user_id = :uid
                        ORDER BY created_at DESC
                        """)
                .param("uid", userId)
                .query((rs, rowNum) -> new FundingInstrumentRecord(
                        rs.getObject("id", UUID.class),
                        rs.getObject("user_id", UUID.class),
                        rs.getString("kind"),
                        rs.getString("external_ref_hash"),
                        rs.getString("masked_display"),
                        Currency.valueOf(rs.getString("currency")),
                        rs.getString("status")))
                .list();
    }

    public Optional<FundingInstrumentRecord> findFundingInstrumentById(UUID id) {
        return jdbc.sql("""
                        SELECT id, user_id, kind, external_ref_hash, masked_display, currency, status
                        FROM funding_instruments
                        WHERE id = :id
                        """)
                .param("id", id)
                .query((rs, rowNum) -> new FundingInstrumentRecord(
                        rs.getObject("id", UUID.class),
                        rs.getObject("user_id", UUID.class),
                        rs.getString("kind"),
                        rs.getString("external_ref_hash"),
                        rs.getString("masked_display"),
                        Currency.valueOf(rs.getString("currency")),
                        rs.getString("status")))
                .optional();
    }

    public FundingInstrumentRecord insertFundingInstrument(
            UUID id, UUID userId, String kind, String externalRefHash, String maskedDisplay,
            Currency currency, Instant now) {
        jdbc.sql("""
                        INSERT INTO funding_instruments (
                            id, user_id, kind, external_ref_hash, masked_display, currency, status, created_at
                        ) VALUES (
                            :id, :uid, :kind, :hash, :masked, :curr, 'ACTIVE', :now
                        )
                        """)
                .param("id", id)
                .param("uid", userId)
                .param("kind", kind)
                .param("hash", externalRefHash)
                .param("masked", maskedDisplay)
                .param("curr", currency.name())
                .param("now", Timestamp.from(now))
                .update();
        return findFundingInstrumentById(id).orElseThrow();
    }

    private static AccountRecord mapAccount(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new AccountRecord(
                rs.getObject("id", UUID.class),
                rs.getObject("user_id", UUID.class),
                rs.getString("account_number"),
                rs.getString("type"),
                rs.getString("account_class"),
                NormalSide.valueOf(rs.getString("normal_side")),
                Currency.valueOf(rs.getString("currency")),
                rs.getString("status"),
                rs.getBoolean("allow_negative"),
                rs.getLong("balance_minor"),
                rs.getLong("version"),
                rs.getTimestamp("created_at").toInstant());
    }
}
