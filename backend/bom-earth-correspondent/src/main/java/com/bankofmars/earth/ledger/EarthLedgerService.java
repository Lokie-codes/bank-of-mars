package com.bankofmars.earth.ledger;

import java.sql.Array;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Earth correspondent double-entry ledger poster.
 * Two completely independent ACID databases — zero cross-planet joins.
 */
@Service
public class EarthLedgerService {

    public record EarthLeg(UUID accountId, String side, long amountMinor, String currency) {}

    public record EarthAccount(UUID id, String accountNumber, String type, String normalSide, String currency, long balanceMinor, boolean allowNegative) {}

    private final JdbcClient jdbc;
    private final JdbcTemplate jdbcTemplate;

    public EarthLedgerService(JdbcClient jdbc, JdbcTemplate jdbcTemplate) {
        this.jdbc = jdbc;
        this.jdbcTemplate = jdbcTemplate;
    }

    public UUID findAccountId(String accountNumber) {
        return jdbc.sql("SELECT id FROM earth_accounts WHERE account_number = :num")
                .param("num", accountNumber)
                .query(UUID.class)
                .single();
    }

    public long balanceOf(String accountNumber) {
        Long val = jdbc.sql("SELECT balance_minor FROM earth_accounts WHERE account_number = :num")
                .param("num", accountNumber)
                .query(Long.class)
                .single();
        return val == null ? 0L : val;
    }

    @Transactional
    public UUID postJournal(String wireRef, Instant now, List<EarthLeg> legs) {
        UUID journalId = UUID.randomUUID();
        List<UUID> sortedIds = legs.stream().map(EarthLeg::accountId).distinct().sorted(Comparator.naturalOrder()).toList();

        Map<UUID, EarthAccount> locked = new HashMap<>();
        jdbcTemplate.query(
                con -> {
                    Array arr = con.createArrayOf("uuid", sortedIds.toArray(UUID[]::new));
                    var ps = con.prepareStatement("""
                            SELECT id, account_number, type, normal_side, currency, balance_minor, allow_negative
                            FROM earth_accounts
                            WHERE id = ANY(?)
                            ORDER BY id ASC
                            FOR UPDATE
                            """);
                    ps.setArray(1, arr);
                    return ps;
                },
                rs -> {
                    UUID id = rs.getObject("id", UUID.class);
                    locked.put(id, new EarthAccount(
                            id,
                            rs.getString("account_number"),
                            rs.getString("type"),
                            rs.getString("normal_side"),
                            rs.getString("currency"),
                            rs.getLong("balance_minor"),
                            rs.getBoolean("allow_negative")));
                });

        Map<UUID, Long> deltaByAcct = new HashMap<>();
        for (EarthLeg leg : legs) {
            EarthAccount acct = locked.get(leg.accountId());
            if (acct == null) {
                throw new IllegalArgumentException("Earth account not found: " + leg.accountId());
            }
            boolean inc = ("DEBIT".equals(acct.normalSide()) && "DEBIT".equals(leg.side()))
                    || ("CREDIT".equals(acct.normalSide()) && "CREDIT".equals(leg.side()));
            deltaByAcct.merge(leg.accountId(), inc ? leg.amountMinor() : -leg.amountMinor(), Math::addExact);
        }

        Timestamp ts = Timestamp.from(now);
        for (EarthLeg leg : legs) {
            jdbc.sql("""
                            INSERT INTO earth_ledger_entries (
                                id, journal_id, account_id, side, amount_minor, currency, wire_ref, created_at
                            ) VALUES (
                                :id, :jid, :aid, :side, :amt, :curr, :wref, :now
                            )
                            """)
                    .param("id", UUID.randomUUID())
                    .param("jid", journalId)
                    .param("aid", leg.accountId())
                    .param("side", leg.side())
                    .param("amt", leg.amountMinor())
                    .param("curr", leg.currency())
                    .param("wref", wireRef)
                    .param("now", ts)
                    .update();
        }

        for (UUID acctId : sortedIds) {
            long delta = deltaByAcct.getOrDefault(acctId, 0L);
            jdbc.sql("""
                            UPDATE earth_accounts
                            SET balance_minor = balance_minor + :delta,
                                version = version + 1,
                                updated_at = :now
                            WHERE id = :id
                            """)
                    .param("delta", delta)
                    .param("now", ts)
                    .param("id", acctId)
                    .update();
        }
        return journalId;
    }
}
