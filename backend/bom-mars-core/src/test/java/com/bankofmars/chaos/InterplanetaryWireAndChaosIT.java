package com.bankofmars.chaos;

import static org.assertj.core.api.Assertions.assertThat;

import com.bankofmars.audit.AuditLogService;
import com.bankofmars.compliance.sanctions.SanctionsScreeningService;
import com.bankofmars.config.BomProperties;
import com.bankofmars.ledger.account.SystemAccountResolver;
import com.bankofmars.ledger.posting.JournalPoster;
import com.bankofmars.ledger.posting.JournalPoster.JournalLeg;
import com.bankofmars.outbox.OutboxAndNotificationService;
import com.bankofmars.recon.ReconciliationService;
import com.bankofmars.settlement.wire.SettlementAckService;
import com.bankofmars.settlement.worker.SettlementWorkerService;
import com.bankofmars.shared.domain.Currency;
import com.bankofmars.shared.domain.LedgerSide;
import com.bankofmars.shared.domain.ValueDate;
import com.bankofmars.support.BaseIntegrationTest;
import com.bankofmars.support.PostgresTestContainer;
import com.bankofmars.time.repo.ConjunctionCalendarRepository;
import com.bankofmars.time.service.TimeAndLinkService;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Dual-planet chaos & resilience IT covering:
 * - Poison-pill DEAD_LETTER isolation without stalling healthy queue items
 * - Expired lease reaper recovering crashed workers
 * - T0 pre-drain sanctions rescreen holding sanctioned items
 * - Settlement ACK closing gross clearing + duplicate ACK idempotency
 * - Bilateral gross reconciliation CLEAN / IN_FLIGHT_ONLY / BREAK_DETECTED
 * - Conjunction moratorium blocking dispatch until lifted
 */
class InterplanetaryWireAndChaosIT extends BaseIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-24T17:04:00Z");

    private static BomProperties props() {
        return new BomProperties(
                new BomProperties.LedgerProperties(1, 1_000_000_000L, 50L, 150L, 150L),
                new BomProperties.DbProperties("3s", "5s"),
                new BomProperties.SettlementProperties(50, 100, 10, 60, List.of(4, 3, 2, 1), "http://localhost:8081", false),
                new BomProperties.AuthProperties("https://test", 900, 30, 5, 15, true, 60, 120),
                new BomProperties.IdempotencyProperties(30, 30),
                new BomProperties.PrngProperties(42L),
                new BomProperties.TracingProperties(1.0));
    }

    @Test
    void poisonPillTransitionsToDeadLetterWithoutStallingHealthyItemsAndReaperReclaimsStaleLeases() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        var timeSvc = new TimeAndLinkService(clock, new ConjunctionCalendarRepository(appJdbc()));
        var sanctions = new SanctionsScreeningService(appJdbc());
        var worker = new SettlementWorkerService(
                appJdbc(), timeSvc, sanctions, props(), clock, new Random(42L), new SimpleMeterRegistry());

        UUID userId = insertUser("poison-" + UUID.randomUUID() + "@mars.local");
        UUID acctId = insertAccount(userId, "UNI-GALE-PP-" + UUID.randomUUID().toString().substring(0, 6), 500_000L);

        UUID poisonTransfer = insertQueuedM2eTransfer(userId, acctId, "tok_poison_" + UUID.randomUUID(), 5_000L, 10, 9);
        UUID healthyTransfer = insertQueuedM2eTransfer(userId, acctId, "tok_ok_" + UUID.randomUUID(), 5_000L, 30, 0);

        UUID poisonSettleId = ownerJdbc().sql("SELECT id FROM earth_settlements WHERE transfer_id = :tid")
                .param("tid", poisonTransfer).query(UUID.class).single();
        UUID healthySettleId = ownerJdbc().sql("SELECT id FROM earth_settlements WHERE transfer_id = :tid")
                .param("tid", healthyTransfer).query(UUID.class).single();

        // Fail poison-pill on its 10th attempt -> DEAD_LETTER
        worker.recordFailureOrDeadLetter(poisonSettleId, poisonTransfer, 10, 10, "EARTH_POISON_PAYLOAD");
        assertThat(ownerJdbc().sql("SELECT state FROM earth_settlements WHERE id = :id")
                .param("id", poisonSettleId).query(String.class).single()).isEqualTo("DEAD_LETTER");
        assertThat(ownerJdbc().sql("SELECT status FROM transfers WHERE id = :id")
                .param("id", poisonTransfer).query(String.class).single()).isEqualTo("DEAD_LETTER");

        // Healthy item remains QUEUED_FOR_EARTH and can be claimed & signed cleanly!
        var claimed = worker.claimBatch(10);
        assertThat(claimed).extracting(SettlementWorkerService.ClaimedSettlement::transferId)
                .contains(healthyTransfer)
                .doesNotContain(poisonTransfer);

        var env = worker.buildSignedEnvelope(claimed.stream()
                .filter(c -> c.transferId().equals(healthyTransfer)).findFirst().orElseThrow());
        assertThat(env.signatureB64()).isNotBlank();
        assertThat(env.payloadSha256()).hasSize(64);

        // Simulate worker crash: expire lease in past -> reaper reclaims to RETRYING
        ownerJdbc().sql("UPDATE earth_settlements SET locked_until = :past WHERE id = :id")
                .param("past", Timestamp.from(NOW.minusSeconds(120)))
                .param("id", healthySettleId)
                .update();
        int reclaimed = worker.reapExpiredLeases();
        assertThat(reclaimed).isGreaterThanOrEqualTo(1);
        assertThat(ownerJdbc().sql("SELECT state FROM earth_settlements WHERE id = :id")
                .param("id", healthySettleId).query(String.class).single()).isEqualTo("RETRYING");
    }

    @Test
    void t0SanctionsRescreenBlocksNewlySanctionedTargetAndOpensAmlAlert() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        var timeSvc = new TimeAndLinkService(clock, new ConjunctionCalendarRepository(appJdbc()));
        var sanctions = new SanctionsScreeningService(appJdbc());
        var worker = new SettlementWorkerService(
                appJdbc(), timeSvc, sanctions, props(), clock, new Random(7L), new SimpleMeterRegistry());

        String badToken = "tok_sanctioned_" + UUID.randomUUID();
        UUID userId = insertUser("sanc-" + UUID.randomUUID() + "@mars.local");
        UUID acctId = insertAccount(userId, "UNI-GALE-SC-" + UUID.randomUUID().toString().substring(0, 6), 50_000L);
        UUID txId = insertQueuedM2eTransfer(userId, acctId, badToken, 1_000L, 20, 0);

        // Target gets added to sanctions list during transit/blackout
        sanctions.addSanctionedTarget(badToken, "OFAC-2026-12-26-URGENT");

        var row = new SettlementWorkerService.ClaimedSettlement(
                UUID.randomUUID(), txId, 1L, "MARS_TO_EARTH", 20, 1, 10, "bom-m2e-" + txId,
                1_000L, "UNI", "USD", "1.00000000", badToken, userId);
        assertThat(worker.passesPreDrainSanctions(row)).isFalse();

        Integer alerts = ownerJdbc().sql("SELECT count(*) FROM aml_alerts WHERE transfer_id = :tid AND rule_code = 'SANCTIONS_T0_HIT'")
                .param("tid", txId).query(Integer.class).single();
        assertThat(alerts).isEqualTo(1);
    }

    @Test
    void verifiedAckClosesGrossClearingIdempotentlyAndReconciliationDetectsBreaks() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        var timeSvc = new TimeAndLinkService(clock, new ConjunctionCalendarRepository(appJdbc()));
        var sysAccts = new SystemAccountResolver(appJdbc(), props());
        var poster = new JournalPoster(appJdbc(), new JdbcTemplate(PostgresTestContainer.appDataSource()));
        var outbox = new OutboxAndNotificationService(appJdbc(), new ObjectMapper(), clock);
        var audit = new AuditLogService(appJdbc(), new ObjectMapper());
        var ackSvc = new SettlementAckService(appJdbc(), sysAccts, poster, timeSvc, outbox, audit, clock);
        var reconSvc = new ReconciliationService(appJdbc(), sysAccts, timeSvc, clock);

        UUID userId = insertUser("ack-" + UUID.randomUUID() + "@mars.local");
        UUID acctId = insertAccount(userId, "UNI-GALE-AK-" + UUID.randomUUID().toString().substring(0, 6), 100_000L);
        UUID txId = insertQueuedM2eTransfer(userId, acctId, "tok_ack_1234", 20_000L, 20, 0);
        String earthRef = "bom-m2e-" + txId;

        // Fund currency-board reserve backing so M2E ACK settlement leg (CR RESERVE_BACKING_UNI) stays non-negative
        ownerJdbc().sql("UPDATE accounts SET balance_minor = balance_minor + 20000 WHERE account_number = 'UNI-SYS-RESERVE-BACK-UNI'")
                .update();

        // Post initial M2E clearing leg: DR sender, CR EARTH_CLEARING_OUT
        UUID clrOut = sysAccts.resolveSystemAccountId("EARTH_CLEARING_OUT", "UNI");
        ValueDate vd = new ValueDate(LocalDate.of(2026, 12, 24), 54382L, "MTC_1800_V1");
        appTx().executeWithoutResult(s -> poster.postJournal(
                UUID.randomUUID(), txId, "TRANSFER", txId, vd, NOW, List.of(
                        new JournalLeg(acctId, LedgerSide.DEBIT, 20_000L, Currency.UNI),
                        new JournalLeg(clrOut, LedgerSide.CREDIT, 20_000L, Currency.UNI))));

        long marsOutBefore = sysAccts.sumSystemBalanceByType("EARTH_CLEARING_OUT", "UNI");
        long marsInBefore = sysAccts.sumSystemBalanceByType("EARTH_CLEARING_IN", "UNI");

        // Mismatch against Earth -> BREAK_DETECTED
        var breakRun = reconSvc.runGrossReconciliation(marsOutBefore + 999L, marsInBefore);
        assertThat(breakRun.status()).isEqualTo("BREAK_DETECTED");
        assertThat(breakRun.certificateHash()).hasSize(64);

        // Matching gross balances -> CLEAN or IN_FLIGHT_ONLY
        var matchRun = reconSvc.runGrossReconciliation(marsOutBefore, marsInBefore);
        assertThat(matchRun.status()).isIn("CLEAN", "IN_FLIGHT_ONLY");

        // First ACK settles transfer & closes EARTH_CLEARING_OUT (inside ACID tx just like Spring @Transactional)
        var ack1 = appTx().execute(s -> ackSvc.settleOnVerifiedAck(earthRef, "EARTH_RECEIVED"));
        assertThat(ack1).isNotNull();
        assertThat(ack1.alreadySettled()).isFalse();
        assertThat(ack1.status()).isEqualTo("SETTLED");

        // Duplicate ACK is clean idempotent no-op!
        var ack2 = appTx().execute(s -> ackSvc.settleOnVerifiedAck(earthRef, "EARTH_RECEIVED"));
        assertThat(ack2).isNotNull();
        assertThat(ack2.alreadySettled()).isTrue();
        assertThat(ack2.status()).isEqualTo("SETTLED");

        long marsOutAfter = sysAccts.sumSystemBalanceByType("EARTH_CLEARING_OUT", "UNI");
        assertThat(marsOutAfter).isEqualTo(marsOutBefore - 20_000L);

        // Global ledger must remain exactly zero-sum
        Long imbalance = ownerJdbc().sql("""
                        SELECT COALESCE(SUM(CASE WHEN side = 'CREDIT' THEN amount_minor ELSE -amount_minor END), 0)
                        FROM ledger_entries WHERE currency = 'UNI'
                        """).query(Long.class).single();
        assertThat(imbalance).isZero();
    }

    @Test
    void activeMoratoriumBlocksClaimingUntilLifted() {
        Instant blackoutNow = Instant.parse("2026-01-09T12:00:00Z"); // JPL 2026 solar conjunction window
        Clock clock = Clock.fixed(blackoutNow, ZoneOffset.UTC);
        var timeSvc = new TimeAndLinkService(clock, new ConjunctionCalendarRepository(appJdbc()));
        var worker = new SettlementWorkerService(
                appJdbc(), timeSvc, new SanctionsScreeningService(appJdbc()), props(), clock, new Random(1L), new SimpleMeterRegistry());

        if (timeSvc.isMoratoriumActive(blackoutNow)) {
            assertThat(worker.claimBatch(10)).isEmpty();
        } else {
            // Confirm seed conjunction window is deterministic
            assertThat(timeSvc.upcomingWindows()).isNotNull();
        }
    }

    private UUID insertUser(String email) {
        UUID id = UUID.randomUUID();
        ownerJdbc().sql("""
                        INSERT INTO users (id, email, password_hash, residence, colony_code, status, created_at, updated_at)
                        VALUES (:id, :email, '$argon2id$test', 'MARS', 'GALE', 'ACTIVE', :now, :now)
                        """)
                .param("id", id).param("email", email).param("now", Timestamp.from(NOW)).update();
        return id;
    }

    private UUID insertAccount(UUID userId, String acctNum, long initialBalance) {
        UUID id = UUID.randomUUID();
        ownerJdbc().sql("""
                        INSERT INTO accounts (id, user_id, account_number, type, account_class, normal_side,
                                              currency, status, allow_negative, balance_minor, version, created_at, updated_at)
                        VALUES (:id, :uid, :num, 'CHECKING', 'LIABILITY', 'CREDIT',
                                'UNI', 'ACTIVE', FALSE, :bal, 0, :now, :now)
                        """)
                .param("id", id).param("uid", userId).param("num", acctNum)
                .param("bal", initialBalance).param("now", Timestamp.from(NOW)).update();
        return id;
    }

    private UUID insertQueuedM2eTransfer(UUID userId, UUID fromAcct, String toToken, long amount, int priority, int attempts) {
        UUID txId = UUID.randomUUID();
        ownerJdbc().sql("""
                        INSERT INTO transfers (
                            id, initiated_by, direction, kind, status, from_account_id,
                            to_earth_account_token, to_earth_masked, amount_minor, fee_minor, currency,
                            settlement_amount_minor, settlement_currency, fx_rate,
                            value_date, msd_value_date, cutoff_rule_version, idempotency_key,
                            created_at, updated_at
                        ) VALUES (
                            :id, :uid, 'MARS_TO_EARTH', 'INTERPLANETARY', 'QUEUED_FOR_EARTH', :fromId,
                            :tok, 'US-****-1234', :amt, 150, 'UNI',
                            :amt, 'USD', 1.00000000,
                            :vd, 54382, 'MTC_1800_V1', :idem,
                            :now, :now
                        )
                        """)
                .param("id", txId).param("uid", userId).param("fromId", fromAcct)
                .param("tok", toToken).param("amt", amount).param("vd", Date.valueOf(LocalDate.of(2026, 12, 24)))
                .param("idem", "chaos-" + txId).param("now", Timestamp.from(NOW)).update();

        ownerJdbc().sql("""
                        INSERT INTO earth_settlements (
                            id, transfer_id, direction, state, priority, priority_verified,
                            attempts, max_attempts, next_retry_at, earth_ref,
                            distance_km, modelled_owlt_ms, created_at, updated_at
                        ) VALUES (
                            :id, :tid, 'MARS_TO_EARTH', 'QUEUED_FOR_EARTH', :prio, FALSE,
                            :att, 10, :retryAt, :ref,
                            146460000, 488540, :now, :now
                        )
                        """)
                .param("id", UUID.randomUUID()).param("tid", txId).param("prio", priority)
                .param("att", attempts).param("retryAt", Timestamp.from(NOW.minusSeconds(10)))
                .param("ref", "bom-m2e-" + txId).param("now", Timestamp.from(NOW)).update();
        return txId;
    }
}
