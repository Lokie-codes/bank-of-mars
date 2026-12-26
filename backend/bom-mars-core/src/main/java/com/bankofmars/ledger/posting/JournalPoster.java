package com.bankofmars.ledger.posting;

import com.bankofmars.shared.domain.Currency;
import com.bankofmars.shared.domain.LedgerSide;
import com.bankofmars.shared.domain.NormalSide;
import com.bankofmars.shared.domain.ValueDate;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import java.sql.Array;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Hot-path double-entry journal poster (ADR-004, ADR-005).
 *
 * Guarantees:
 * 1. Acquires ordered pessimistic locks ({@code ORDER BY id FOR UPDATE}) over EVERY touched
 *    customer AND system account in a single query -> zero deadlocks.
 * 2. Validates {@code status = ACTIVE} and {@code allow_negative || resultingBalance >= 0} after lock.
 * 3. Updates cached {@code balance_minor} in each account's {@code normal_side} sign convention
 *    ({@code DEBIT}-normal: DR adds, CR subtracts; {@code CREDIT}-normal: CR adds, DR subtracts).
 * 4. Inserts immutable {@code ledger_entries} verified at COMMIT by PG16 deferred trigger
 *    {@code trg_ledger_balanced}.
 */
@Component
public class JournalPoster {

    public record JournalLeg(
            UUID accountId,
            LedgerSide side,
            long amountMinor,
            Currency currency
    ) {
        public JournalLeg {
            if (accountId == null || side == null || currency == null) {
                throw new IllegalArgumentException("Journal leg fields must not be null");
            }
            if (amountMinor <= 0) {
                throw new IllegalArgumentException("Journal leg amountMinor must be > 0, got: " + amountMinor);
            }
        }
    }

    public record LockedAccount(
            UUID id,
            String status,
            boolean allowNegative,
            NormalSide normalSide,
            Currency currency,
            long balanceMinor,
            long version
    ) {}

    public record LedgerEntryView(
            UUID id,
            long sequence,
            UUID journalId,
            UUID transferId,
            String sourceType,
            LedgerSide side,
            long amountMinor,
            Currency currency,
            String valueDate,
            long msdValueDate,
            Instant createdAt
    ) {}

    private final JdbcClient jdbc;
    private final JdbcTemplate jdbcTemplate;

    public JournalPoster(JdbcClient jdbc, JdbcTemplate jdbcTemplate) {
        this.jdbc = jdbc;
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Posts a balanced double-entry journal inside the caller's active ACID transaction.
     *
     * @return the generated {@code journal_id}
     */
    public UUID postJournal(
            UUID journalId,
            UUID transferId,
            String sourceType,
            UUID sourceId,
            ValueDate valueDate,
            Instant now,
            List<JournalLeg> legs) {
        if (legs == null || legs.size() < 2) {
            throw new IllegalArgumentException("A double-entry journal requires at least 2 legs");
        }
        verifyBalancedInMemory(legs);

        // 1. Collect DISTINCT account UUIDs sorted ascending -> deadlock-free lock order (ADR-005)
        List<UUID> sortedAccountIds = legs.stream()
                .map(JournalLeg::accountId)
                .distinct()
                .sorted(Comparator.naturalOrder())
                .toList();

        Map<UUID, LockedAccount> locked = lockAccountsOrdered(sortedAccountIds);
        if (locked.size() != sortedAccountIds.size()) {
            throw DomainException.notFound("One or more accounts referenced by journal do not exist");
        }

        // 2. Compute net normal-side balance delta per account
        Map<UUID, Long> deltaByAccount = new HashMap<>();
        for (JournalLeg leg : legs) {
            LockedAccount acct = locked.get(leg.accountId());
            if (!"ACTIVE".equals(acct.status())) {
                throw new DomainException(ErrorCode.ILLEGAL_STATE_TRANSITION, "Account is not ACTIVE");
            }
            if (acct.currency() != leg.currency()) {
                throw new DomainException(ErrorCode.VALIDATION_FAILED, "Account currency mismatch");
            }
            long signedDelta = computeNormalSideDelta(acct.normalSide(), leg.side(), leg.amountMinor());
            deltaByAccount.merge(leg.accountId(), signedDelta, Math::addExact);
        }

        // 3. Enforce non-negative invariant after lock acquisition
        for (UUID acctId : sortedAccountIds) {
            LockedAccount acct = locked.get(acctId);
            long newBalance = Math.addExact(acct.balanceMinor(), deltaByAccount.getOrDefault(acctId, 0L));
            if (!acct.allowNegative() && newBalance < 0L) {
                throw new DomainException(ErrorCode.INSUFFICIENT_FUNDS, "Insufficient funds for debit");
            }
        }

        // 4. Insert immutable ledger_entries
        Timestamp tsNow = Timestamp.from(now);
        Date sqlValueDate = Date.valueOf(valueDate.earthDate());
        for (JournalLeg leg : legs) {
            jdbc.sql("""
                            INSERT INTO ledger_entries (
                                id, journal_id, account_id, transfer_id, source_type, source_id,
                                side, amount_minor, currency, value_date, msd_value_date, created_at
                            ) VALUES (
                                :id, :journalId, :accountId, :transferId, :sourceType, :sourceId,
                                :side, :amountMinor, :currency, :valueDate, :msdValueDate, :createdAt
                            )
                            """)
                    .param("id", UUID.randomUUID())
                    .param("journalId", journalId)
                    .param("accountId", leg.accountId())
                    .param("transferId", transferId)
                    .param("sourceType", sourceType)
                    .param("sourceId", sourceId)
                    .param("side", leg.side().name())
                    .param("amountMinor", leg.amountMinor())
                    .param("currency", leg.currency().name())
                    .param("valueDate", sqlValueDate)
                    .param("msdValueDate", valueDate.msdValueDate())
                    .param("createdAt", tsNow)
                    .update();
        }

        // 5. Update cached balances + monotonic version counter in sorted order
        for (UUID acctId : sortedAccountIds) {
            long delta = deltaByAccount.getOrDefault(acctId, 0L);
            jdbc.sql("""
                            UPDATE accounts
                            SET balance_minor = balance_minor + :delta,
                                version = version + 1,
                                updated_at = :now
                            WHERE id = :id
                            """)
                    .param("delta", delta)
                    .param("now", tsNow)
                    .param("id", acctId)
                    .update();
        }
        return journalId;
    }

    public Map<UUID, LockedAccount> lockAccountsOrdered(List<UUID> sortedAccountIds) {
        UUID[] idArray = sortedAccountIds.toArray(UUID[]::new);
        Map<UUID, LockedAccount> result = new HashMap<>();
        jdbcTemplate.query(
                con -> {
                    Array pgArray = con.createArrayOf("uuid", idArray);
                    var ps = con.prepareStatement("""
                            SELECT id, status, allow_negative, normal_side, currency, balance_minor, version
                            FROM accounts
                            WHERE id = ANY(?)
                            ORDER BY id ASC
                            FOR UPDATE
                            """);
                    ps.setArray(1, pgArray);
                    return ps;
                },
                rs -> {
                    UUID id = rs.getObject("id", UUID.class);
                    result.put(id, new LockedAccount(
                            id,
                            rs.getString("status"),
                            rs.getBoolean("allow_negative"),
                            NormalSide.valueOf(rs.getString("normal_side")),
                            Currency.valueOf(rs.getString("currency")),
                            rs.getLong("balance_minor"),
                            rs.getLong("version")));
                });
        return result;
    }

    public List<LedgerEntryView> listAccountEntries(UUID accountId, Long afterSequence, int limit) {
        if (afterSequence == null) {
            return jdbc.sql("""
                            SELECT id, sequence, journal_id, transfer_id, source_type, side,
                                   amount_minor, currency, value_date, msd_value_date, created_at
                            FROM ledger_entries
                            WHERE account_id = :aid
                            ORDER BY sequence DESC
                            LIMIT :limit
                            """)
                    .param("aid", accountId)
                    .param("limit", limit)
                    .query(JournalPoster::mapEntry)
                    .list();
        }
        return jdbc.sql("""
                        SELECT id, sequence, journal_id, transfer_id, source_type, side,
                               amount_minor, currency, value_date, msd_value_date, created_at
                        FROM ledger_entries
                        WHERE account_id = :aid AND sequence < :seq
                        ORDER BY sequence DESC
                        LIMIT :limit
                        """)
                .param("aid", accountId)
                .param("seq", afterSequence)
                .param("limit", limit)
                .query(JournalPoster::mapEntry)
                .list();
    }

    public static long computeNormalSideDelta(NormalSide normalSide, LedgerSide side, long amountMinor) {
        boolean increases = (normalSide == NormalSide.DEBIT && side == LedgerSide.DEBIT)
                || (normalSide == NormalSide.CREDIT && side == LedgerSide.CREDIT);
        return increases ? amountMinor : -amountMinor;
    }

    private static void verifyBalancedInMemory(List<JournalLeg> legs) {
        Map<Currency, Long> netByCurrency = new HashMap<>();
        Map<Currency, Integer> countByCurrency = new HashMap<>();
        for (JournalLeg leg : legs) {
            long signed = leg.side() == LedgerSide.CREDIT ? leg.amountMinor() : -leg.amountMinor();
            netByCurrency.merge(leg.currency(), signed, Math::addExact);
            countByCurrency.merge(leg.currency(), 1, Integer::sum);
        }
        for (var entry : netByCurrency.entrySet()) {
            if (countByCurrency.getOrDefault(entry.getKey(), 0) < 2) {
                throw new IllegalArgumentException("Currency " + entry.getKey() + " must have at least 2 legs");
            }
            if (entry.getValue() != 0L) {
                throw new IllegalArgumentException(
                        "Unbalanced journal for " + entry.getKey() + ": net=" + entry.getValue());
            }
        }
    }

    private static LedgerEntryView mapEntry(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new LedgerEntryView(
                rs.getObject("id", UUID.class),
                rs.getLong("sequence"),
                rs.getObject("journal_id", UUID.class),
                rs.getObject("transfer_id", UUID.class),
                rs.getString("source_type"),
                LedgerSide.valueOf(rs.getString("side")),
                rs.getLong("amount_minor"),
                Currency.valueOf(rs.getString("currency")),
                rs.getDate("value_date").toLocalDate().toString(),
                rs.getLong("msd_value_date"),
                rs.getTimestamp("created_at").toInstant());
    }
}
