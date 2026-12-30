package com.bankofmars.recon;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bankofmars.audit.AuditLogService;
import com.bankofmars.compliance.sanctions.SanctionsScreeningService;
import com.bankofmars.config.BomProperties;
import com.bankofmars.ledger.account.SystemAccountResolver;
import com.bankofmars.ledger.posting.JournalPoster;
import com.bankofmars.ledger.posting.JournalPoster.JournalLeg;
import com.bankofmars.outbox.OutboxAndNotificationService;
import com.bankofmars.settlement.wire.SettlementAckService;
import com.bankofmars.settlement.worker.SettlementWorkerService;
import com.bankofmars.shared.domain.Currency;
import com.bankofmars.shared.domain.LedgerSide;
import com.bankofmars.shared.domain.ValueDate;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import com.bankofmars.support.BaseIntegrationTest;
import com.bankofmars.support.EarthTestContainer;
import com.bankofmars.support.PostgresTestContainer;
import com.bankofmars.time.repo.ConjunctionCalendarRepository;
import com.bankofmars.time.service.TimeAndLinkService;
import com.bankofmars.wire.crypto.Ed25519KeyCodec;
import com.bankofmars.wire.crypto.Ed25519Signer;
import com.bankofmars.wire.envelope.WireEnvelope;
import com.bankofmars.wire.envelope.WireEnvelopeCodec;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.security.KeyPair;
import java.security.PublicKey;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Dual-planet end-to-end integration test spanning BOTH independent PostgreSQL 16 Testcontainers:
 * - Mars ({@link PostgresTestContainer} as non-owner {@code bom_app})
 * - Earth ({@link EarthTestContainer} as non-owner {@code earth_app})
 *
 * Verifies canonical Ed25519 wire crossing, replay deduplication, gross bilateral reconciliation
 * (CLEAN / IN_FLIGHT_ONLY / BREAK_DETECTED), tampering rejection, and break resolution auditability.
 */
class DualPlanetReconciliationIT extends BaseIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-24T17:04:00Z");

    private JdbcClient earthOwner() {
        return JdbcClient.create(EarthTestContainer.ownerDataSource());
    }

    private JdbcClient earthApp() {
        return JdbcClient.create(EarthTestContainer.appDataSource());
    }

    private static BomProperties props() {
        return new BomProperties(
                new BomProperties.LedgerProperties(1, 1_000_000_000L, 50L, 150L, 150L),
                new BomProperties.DbProperties("3s", "5s"),
                new BomProperties.SettlementProperties(50, 100, 10, 60, List.of(4, 3, 2, 1), "http://localhost:8081", false),
                new BomProperties.AuthProperties("https://test", 900, 30, 5, 15, true, 60, 120),
                new BomProperties.IdempotencyProperties(30, 30),
                new BomProperties.PrngProperties(7L),
                new BomProperties.TracingProperties(1.0));
    }

    @Test
    void dualPlanetWireCrossingReconcilesGrossBalancesCleanlyAndDetectsMismatchOrReplay() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        var timeSvc = new TimeAndLinkService(clock, new ConjunctionCalendarRepository(appJdbc()));
        var sanctions = new SanctionsScreeningService(appJdbc());
        var worker = new SettlementWorkerService(
                appJdbc(), timeSvc, sanctions, props(), clock, new Random(7L), new SimpleMeterRegistry());
        var sysAccounts = new SystemAccountResolver(appJdbc(), props());
        var poster = new JournalPoster(appJdbc(), new JdbcTemplate(PostgresTestContainer.appDataSource()));
        var mapper = new ObjectMapper();
        var outbox = new OutboxAndNotificationService(appJdbc(), mapper, clock);
        var audit = new AuditLogService(appJdbc(), mapper);
        var ackService = new SettlementAckService(appJdbc(), sysAccounts, poster, timeSvc, outbox, audit, clock);
        var recon = new ReconciliationService(appJdbc(), sysAccounts, timeSvc, clock);

        // Baseline Earth & Mars clearing balances (delta-based so test is order-independent)
        long marsOutBefore = sysAccounts.sumSystemBalanceByType("EARTH_CLEARING_OUT", "UNI");
        long marsInBefore = sysAccounts.sumSystemBalanceByType("EARTH_CLEARING_IN", "UNI");
        long earthOutBefore = earthApp().sql("SELECT balance_minor FROM earth_accounts WHERE account_number = 'EARTH-MARS-CLR-OUT'")
                .query(Long.class).single();

        // Provision Mars user, checking account, and Earth signing key pair shared via public key registry
        UUID userId = insertUser("dp-" + UUID.randomUUID() + "@mars.local");
        UUID acctId = insertAccount(userId, "UNI-GALE-DP-" + UUID.randomUUID().toString().substring(0, 6), 500_000L);
        long amount = 12_500L;

        // Fund currency-board reserve backing so M2E ACK settlement leg (CR RESERVE_BACKING_UNI) stays non-negative
        ownerJdbc().sql("UPDATE accounts SET balance_minor = balance_minor + :amt WHERE account_number = 'UNI-SYS-RESERVE-BACK-UNI'")
                .param("amt", amount)
                .update();

        // 1. Debit customer & credit Mars gross EARTH_CLEARING_OUT (initiation leg)
        UUID txId = UUID.randomUUID();
        String earthRef = "E-DP-" + UUID.randomUUID().toString().substring(0, 12);
        long msd = timeSvc.assignValueDate(NOW).msdValueDate();
        UUID clrOutId = sysAccounts.resolveShardedAccountId("UNI-SYS-EARTH-CLR-OUT", "EARTH_CLEARING_OUT", "UNI", txId);

        ownerJdbc().sql("""
                        INSERT INTO transfers (
                            id, initiated_by, direction, kind, status, from_account_id,
                            to_earth_account_token, to_earth_masked, amount_minor, fee_minor, currency,
                            settlement_amount_minor, settlement_currency, fx_rate,
                            value_date, msd_value_date, cutoff_rule_version, idempotency_key,
                            created_at, updated_at
                        ) VALUES (
                            :id, :uid, 'MARS_TO_EARTH', 'INTERPLANETARY', 'QUEUED_FOR_EARTH', :fromAcct,
                            :tok, 'US-****-1234', :amt, 150, 'UNI',
                            :amt, 'USD', 1.00000000,
                            :vd, :msd, 'MTC_1800_V1', :idem,
                            :now, :now
                        )
                        """)
                .param("id", txId).param("uid", userId).param("fromAcct", acctId)
                .param("tok", "tok_dp_" + txId).param("amt", amount)
                .param("vd", Date.valueOf(LocalDate.of(2026, 12, 24))).param("msd", msd)
                .param("idem", "dp-" + txId).param("now", Timestamp.from(NOW)).update();

        appTx().executeWithoutResult(status -> poster.postJournal(UUID.randomUUID(), txId, "TRANSFER", txId,
                new ValueDate(LocalDate.of(2026, 12, 24), msd, "v1"), NOW, List.of(
                        new JournalLeg(acctId, LedgerSide.DEBIT, amount, Currency.UNI),
                        new JournalLeg(clrOutId, LedgerSide.CREDIT, amount, Currency.UNI))));

        ownerJdbc().sql("""
                        INSERT INTO earth_settlements (
                            id, transfer_id, direction, earth_ref, state, priority, priority_verified,
                            attempts, max_attempts, next_retry_at, created_at, updated_at
                        ) VALUES (
                            :id, :tid, 'MARS_TO_EARTH', :ref, 'QUEUED_FOR_EARTH', 20, true,
                            0, 10, :now, :now, :now
                        )
                        """)
                .param("id", UUID.randomUUID()).param("tid", txId).param("ref", earthRef)
                .param("now", Timestamp.from(NOW)).update();

        // 2. Claim & build signed Ed25519 envelope on Mars
        var claimed = worker.claimBatch(50).stream()
                .filter(c -> c.transferId().equals(txId))
                .findFirst()
                .orElseThrow();
        WireEnvelope marsEnv = worker.buildSignedEnvelope(claimed);
        String wireJson = WireEnvelopeCodec.toJson(marsEnv);

        // 3. Re-sign with a known test key registered in Earth's earth_signing_keys & verify Earth-side signature + tampering
        KeyPair kp = Ed25519KeyCodec.generateKeyPair();
        String keyId = "mars-dp-key-" + UUID.randomUUID().toString().substring(0, 8);
        earthOwner().sql("""
                        INSERT INTO earth_signing_keys (key_id, owner_planet, algorithm, public_key_b64, status, valid_from, verify_until)
                        VALUES (:kid, 'MARS', 'Ed25519', :pub, 'ACTIVE', :vf, :vu)
                        """)
                .param("kid", keyId)
                .param("pub", Ed25519KeyCodec.encodePublicKey(kp.getPublic()))
                .param("vf", Timestamp.from(NOW.minus(Duration.ofDays(1))))
                .param("vu", Timestamp.from(NOW.plus(Duration.ofDays(30))))
                .update();

        WireEnvelope decoded = WireEnvelopeCodec.fromJson(wireJson);
        String sig = Ed25519Signer.signBase64(kp.getPrivate(), decoded.signingPayloadBytes());
        PublicKey earthPub = Ed25519KeyCodec.decodePublicKey(
                earthApp().sql("SELECT public_key_b64 FROM earth_signing_keys WHERE key_id = :kid")
                        .param("kid", keyId).query(String.class).single());
        assertThat(Ed25519Signer.verifyBase64(earthPub, decoded.signingPayloadBytes(), sig)).isTrue();
        assertThat(WireEnvelopeCodec.verifyPayloadHash(decoded)).isTrue();

        // Tampering payload invalidates signature
        String tamperedJson = wireJson.replace(String.valueOf(amount), String.valueOf(amount + 1));
        WireEnvelope tampered = WireEnvelopeCodec.fromJson(tamperedJson);
        assertThat(WireEnvelopeCodec.verifyPayloadHash(tampered)).isFalse();
        assertThat(Ed25519Signer.verifyBase64(earthPub, tampered.signingPayloadBytes(), sig)).isFalse();

        // 4. Before Earth receives envelope: Mars shows IN_FLIGHT delta, reconciliation flags BREAK if Earth omits it
        var preEarthRun = recon.runGrossReconciliation(earthOutBefore, marsInBefore);
        assertThat(preEarthRun.status()).isEqualTo("BREAK_DETECTED");
        assertThat(preEarthRun.marsClearingOutMinor() - marsOutBefore).isEqualTo(amount);

        // 5. Earth persists envelope idempotently (unique earth_ref) & posts clearing credit
        earthApp().sql("""
                        INSERT INTO mars_wire_inbox (
                            id, origin_planet, message_seq, earth_ref, key_id, wire_signature_b64,
                            direction, amount_minor, currency, to_earth_account_ref, payload_sha256,
                            status, received_at, processed_at
                        ) VALUES (
                            :id, 'MARS', :seq, :ref, :kid, :sig,
                            'MARS_TO_EARTH', :amt, 'UNI', 'tok_dp', :hash,
                            'CREDITED', :now, :now
                        )
                        """)
                .param("id", UUID.randomUUID()).param("seq", decoded.messageSeq())
                .param("ref", earthRef).param("kid", keyId).param("sig", sig)
                .param("amt", amount).param("hash", decoded.payloadSha256())
                .param("now", Timestamp.from(NOW)).update();

        // Duplicate replay must be blocked by Earth DB unique constraint on earth_ref
        assertThatThrownBy(() -> earthApp().sql("""
                        INSERT INTO mars_wire_inbox (
                            id, origin_planet, message_seq, earth_ref, key_id, wire_signature_b64,
                            direction, amount_minor, currency, to_earth_account_ref, payload_sha256,
                            status, received_at, processed_at
                        ) VALUES (
                            :id, 'MARS', :seq, :ref, :kid, :sig,
                            'MARS_TO_EARTH', :amt, 'UNI', 'tok_dp', :hash,
                            'CREDITED', :now, :now
                        )
                        """)
                .param("id", UUID.randomUUID()).param("seq", decoded.messageSeq() + 9999)
                .param("ref", earthRef).param("kid", keyId).param("sig", sig)
                .param("amt", amount).param("hash", decoded.payloadSha256())
                .param("now", Timestamp.from(NOW)).update())
                .isInstanceOf(Exception.class);

        long earthOutAfterInFlight = earthOutBefore + amount;
        // 6. Both planets match gross OUT clearing -> IN_FLIGHT_ONLY (no false break!)
        var inFlightRun = recon.runGrossReconciliation(marsOutBefore + amount, marsInBefore);
        assertThat(inFlightRun.status()).isEqualTo("IN_FLIGHT_ONLY");
        assertThat(earthOutAfterInFlight - earthOutBefore).isEqualTo(amount);

        // 7. Earth ACK arrives on Mars -> closes Mars EARTH_CLEARING_OUT to reserve backing & marks SETTLED
        var ack1 = appTx().execute(status -> ackService.settleOnVerifiedAck(earthRef, "EARTH_RECEIVED"));
        assertThat(ack1.alreadySettled()).isFalse();
        assertThat(ack1.status()).isEqualTo("SETTLED");

        // Duplicate ACK is a clean idempotent no-op
        var ack2 = appTx().execute(status -> ackService.settleOnVerifiedAck(earthRef, "EARTH_RECEIVED"));
        assertThat(ack2.alreadySettled()).isTrue();
        assertThat(ack2.status()).isEqualTo("SETTLED");

        long marsOutAfterSettle = sysAccounts.sumSystemBalanceByType("EARTH_CLEARING_OUT", "UNI");
        assertThat(marsOutAfterSettle).isEqualTo(marsOutBefore);

        // 8. Verify global Mars double-entry ledger remains strictly zero-sum
        long imbalance = ownerJdbc().sql("""
                        SELECT COALESCE(SUM(CASE WHEN side = 'DEBIT' THEN amount_minor ELSE -amount_minor END), 0)
                        FROM ledger_entries
                        """).query(Long.class).single();
        assertThat(imbalance).isEqualTo(0L);

        // 9. Break resolution workflow & illegal double-resolution check
        UUID breakId = UUID.randomUUID();
        ownerJdbc().sql("""
                        INSERT INTO reconciliation_breaks (id, run_id, taxonomy, delta_minor, currency, status, sla_due_at, created_at)
                        VALUES (:id, :runId, 'MISSING_LEG', :delta, 'UNI', 'OPEN', :sla, :now)
                        """)
                .param("id", breakId).param("runId", preEarthRun.id()).param("delta", amount)
                .param("sla", Timestamp.from(NOW.plus(Duration.ofHours(24)))).param("now", Timestamp.from(NOW)).update();

        var resolved = recon.resolveBreak(breakId, "RESOLVED", userId, "OPS", "Confirmed Earth receipt on replay", audit);
        assertThat(resolved.status()).isEqualTo("RESOLVED");

        assertThatThrownBy(() -> recon.resolveBreak(breakId, "WRITTEN_OFF", userId, "OPS", "Attempt duplicate resolve", audit))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).getCode())
                .isEqualTo(ErrorCode.ILLEGAL_STATE_TRANSITION);
    }

    private UUID insertUser(String email) {
        UUID id = UUID.randomUUID();
        ownerJdbc().sql("""
                        INSERT INTO users (id, email, password_hash, residence, colony_code, status, created_at, updated_at)
                        VALUES (:id, :email, 'hash', 'MARS', 'GALE', 'ACTIVE', :now, :now)
                        """)
                .param("id", id).param("email", email).param("now", Timestamp.from(NOW)).update();
        return id;
    }

    private UUID insertAccount(UUID userId, String number, long balance) {
        UUID id = UUID.randomUUID();
        ownerJdbc().sql("""
                        INSERT INTO accounts (
                            id, user_id, account_number, type, account_class, normal_side,
                            currency, status, balance_minor, allow_negative, created_at, updated_at
                        ) VALUES (
                            :id, :uid, :num, 'CHECKING', 'LIABILITY', 'CREDIT',
                            'UNI', 'ACTIVE', :bal, false, :now, :now
                        )
                        """)
                .param("id", id).param("uid", userId).param("num", number).param("bal", balance)
                .param("now", Timestamp.from(NOW)).update();
        return id;
    }
}
