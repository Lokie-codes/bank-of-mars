package com.bankofmars.chaos;

import static org.assertj.core.api.Assertions.assertThat;

import com.bankofmars.ledger.posting.JournalPoster;
import com.bankofmars.ledger.posting.JournalPoster.JournalLeg;
import com.bankofmars.shared.domain.Currency;
import com.bankofmars.shared.domain.LedgerSide;
import com.bankofmars.shared.domain.ValueDate;
import com.bankofmars.support.BaseIntegrationTest;
import com.bankofmars.support.PostgresTestContainer;
import com.bankofmars.wire.crypto.Ed25519KeyCodec;
import com.bankofmars.wire.crypto.Ed25519Signer;
import com.bankofmars.wire.envelope.Planet;
import com.bankofmars.wire.envelope.WireEnvelope;
import com.bankofmars.wire.envelope.WireEnvelopeCodec;
import com.bankofmars.wire.envelope.WireMessageKind;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Runnable Java stress benchmark harness (replaces missing k6 CLI in local runs).
 * Executes concurrent real PostgreSQL 16 double-entry journal bursts & Ed25519 wire signing benchmarks,
 * records measured p50/p95/p99 latencies, throughput (TPS), error rate, and ledger zero-sum invariants,
 * and exports JSON results to {@code backend/bom-load-harness/results/java-bench-measured.json}.
 */
class StressBenchmarkHarnessIT extends BaseIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");

    @Test
    void runsMeasuredLedgerAndCryptoStressBenchmarkAndVerifiesInvariants() throws Exception {
        UUID userId = UUID.randomUUID();
        ownerJdbc().sql("""
                        INSERT INTO users (id, email, password_hash, residence, colony_code, status, created_at, updated_at)
                        VALUES (:id, :email, '$argon2id$bench', 'MARS', 'GALE', 'ACTIVE', :now, :now)
                        """)
                .param("id", userId)
                .param("email", "bench-" + userId + "@mars.local")
                .param("now", Timestamp.from(NOW))
                .update();

        int accountPairs = 8;
        List<UUID> senders = new ArrayList<>();
        List<UUID> receivers = new ArrayList<>();
        for (int i = 0; i < accountPairs; i++) {
            senders.add(insertAccount(userId, "MRS-B-S-" + i + "-" + UUID.randomUUID().toString().substring(0, 4), 100_000_000L));
            receivers.add(insertAccount(userId, "MRS-B-R-" + i + "-" + UUID.randomUUID().toString().substring(0, 4), 100_000_000L));
        }
        UUID feeAcct = ownerJdbc().sql("SELECT id FROM accounts WHERE account_number = 'MRS-SYS-FEE-INCOME'")
                .query(UUID.class).single();

        JournalPoster poster = new JournalPoster(appJdbc(), new JdbcTemplate(PostgresTestContainer.appDataSource()));
        ValueDate vd = new ValueDate(LocalDate.of(2026, 12, 26), 54384L, "MTC_1800_V1");

        // 1. PostgreSQL double-entry burst (200 transfers across 16 concurrent virtual threads)
        int totalOps = 200;
        int concurrency = 16;
        ConcurrentLinkedQueue<Long> ledgerLatenciesMicros = new ConcurrentLinkedQueue<>();
        AtomicInteger ledgerErrors = new AtomicInteger();
        AtomicInteger seqCounter = new AtomicInteger();
        CountDownLatch go = new CountDownLatch(1);
        long startLedger = System.nanoTime();

        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int w = 0; w < concurrency; w++) {
                futures.add(pool.submit(() -> {
                    go.await();
                    while (true) {
                        int idx = seqCounter.getAndIncrement();
                        if (idx >= totalOps) break;
                        UUID from = senders.get(idx % accountPairs);
                        UUID to = receivers.get((idx + 1) % accountPairs);
                        long t0 = System.nanoTime();
                        try {
                            appTx().executeWithoutResult(status -> poster.postJournal(
                                    UUID.randomUUID(), null, "TRANSFER", UUID.randomUUID(), vd, NOW,
                                    List.of(
                                            new JournalLeg(from, LedgerSide.DEBIT, 150L, Currency.MRS),
                                            new JournalLeg(to, LedgerSide.CREDIT, 100L, Currency.MRS),
                                            new JournalLeg(feeAcct, LedgerSide.CREDIT, 50L, Currency.MRS))));
                            ledgerLatenciesMicros.add((System.nanoTime() - t0) / 1_000L);
                        } catch (Exception e) {
                            ledgerErrors.incrementAndGet();
                        }
                    }
                    return null;
                }));
            }
            go.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        }
        double ledgerElapsedSec = (System.nanoTime() - startLedger) / 1_000_000_000.0;
        long[] ledgerArr = ledgerLatenciesMicros.stream().mapToLong(Long::longValue).sorted().toArray();
        double ledgerTps = ledgerArr.length / Math.max(0.001, ledgerElapsedSec);

        // 2. Ed25519 sign + canonical JSON + verify burst (500 envelopes across 8 virtual threads)
        int cryptoOps = 500;
        KeyPair kp = Ed25519KeyCodec.generateKeyPair();
        ConcurrentLinkedQueue<Long> cryptoLatenciesMicros = new ConcurrentLinkedQueue<>();
        AtomicInteger cryptoErrors = new AtomicInteger();
        AtomicInteger cryptoCounter = new AtomicInteger();
        long startCrypto = System.nanoTime();

        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int w = 0; w < 8; w++) {
                futures.add(pool.submit(() -> {
                    while (true) {
                        int idx = cryptoCounter.getAndIncrement();
                        if (idx >= cryptoOps) break;
                        long t0 = System.nanoTime();
                        try {
                            WireEnvelope env = WireEnvelope.builder()
                                    .originPlanet(Planet.MARS)
                                    .messageSeq(idx + 1L)
                                    .earthRef("bom-bench-" + idx)
                                    .kind(WireMessageKind.MARS_TO_EARTH_PAYMENT)
                                    .priority(30)
                                    .departedAtUtc(NOW)
                                    .distanceKm(146_460_000L)
                                    .modelledOwltMs(488_540)
                                    .amountMinor(10_000L)
                                    .currency("MRS")
                                    .settlementCurrency("USD")
                                    .fxRate("1.00000000")
                                    .toEarthAccountRef("tok_bench_" + idx)
                                    .keyId("mars-ed25519-2026-q4")
                                    .build();
                            String sig = Ed25519Signer.signBase64(kp.getPrivate(), env.signingPayloadBytes());
                            String json = WireEnvelopeCodec.toJson(env.withSignature(sig));
                            WireEnvelope decoded = WireEnvelopeCodec.fromJson(json);
                            if (!WireEnvelopeCodec.verifyPayloadHash(decoded)
                                    || !Ed25519Signer.verifyBase64(kp.getPublic(), decoded.signingPayloadBytes(), decoded.signatureB64())) {
                                cryptoErrors.incrementAndGet();
                            }
                            cryptoLatenciesMicros.add((System.nanoTime() - t0) / 1_000L);
                        } catch (Exception e) {
                            cryptoErrors.incrementAndGet();
                        }
                    }
                    return null;
                }));
            }
            for (Future<?> f : futures) {
                f.get();
            }
        }
        double cryptoElapsedSec = (System.nanoTime() - startCrypto) / 1_000_000_000.0;
        long[] cryptoArr = cryptoLatenciesMicros.stream().mapToLong(Long::longValue).sorted().toArray();
        double cryptoTps = cryptoArr.length / Math.max(0.001, cryptoElapsedSec);

        // 3. Invariant checks
        Long netImbalance = ownerJdbc().sql("""
                        SELECT COALESCE(SUM(CASE WHEN side = 'CREDIT' THEN amount_minor ELSE -amount_minor END), 0)
                        FROM ledger_entries WHERE currency = 'MRS'
                        """).query(Long.class).single();
        Long negativeAccounts = ownerJdbc().sql("""
                        SELECT count(*) FROM accounts WHERE allow_negative = FALSE AND balance_minor < 0
                        """).query(Long.class).single();

        assertThat(ledgerErrors.get()).isZero();
        assertThat(cryptoErrors.get()).isZero();
        assertThat(netImbalance).isZero();
        assertThat(negativeAccounts).isZero();

        String report = String.format("""
                {
                  "generatedAt": "%s",
                  "environment": "Java 21 virtual threads + PostgreSQL 16 Testcontainer (bom_app non-owner)",
                  "ledgerDoubleEntryBurst": {
                    "ops": %d,
                    "concurrency": %d,
                    "errors": %d,
                    "elapsedSeconds": %.3f,
                    "throughputTps": %.2f,
                    "p50Ms": %.2f,
                    "p95Ms": %.2f,
                    "p99Ms": %.2f
                  },
                  "ed25519WireSignVerifyBurst": {
                    "ops": %d,
                    "concurrency": 8,
                    "errors": %d,
                    "elapsedSeconds": %.3f,
                    "throughputOpsPerSec": %.2f,
                    "p50Ms": %.2f,
                    "p95Ms": %.2f,
                    "p99Ms": %.2f
                  },
                  "invariants": {
                    "netLedgerImbalanceMinor": %d,
                    "negativeNonOverdraftAccounts": %d
                  }
                }
                """,
                Instant.now().toString(),
                totalOps, concurrency, ledgerErrors.get(), ledgerElapsedSec, ledgerTps,
                percentile(ledgerArr, 50) / 1000.0, percentile(ledgerArr, 95) / 1000.0, percentile(ledgerArr, 99) / 1000.0,
                cryptoOps, cryptoErrors.get(), cryptoElapsedSec, cryptoTps,
                percentile(cryptoArr, 50) / 1000.0, percentile(cryptoArr, 95) / 1000.0, percentile(cryptoArr, 99) / 1000.0,
                netImbalance, negativeAccounts);

        Path outPath = Path.of("../bom-load-harness/results/java-bench-measured.json").toAbsolutePath().normalize();
        Files.createDirectories(outPath.getParent());
        Files.writeString(outPath, report);
        System.out.println("=== JAVA STRESS BENCHMARK REPORT ===\n" + report);
    }

    private static long percentile(long[] sorted, int p) {
        if (sorted.length == 0) return 0L;
        int idx = (int) Math.ceil((p / 100.0) * sorted.length) - 1;
        return sorted[Math.max(0, Math.min(sorted.length - 1, idx))];
    }

    private UUID insertAccount(UUID userId, String acctNum, long initialBalance) {
        UUID id = UUID.randomUUID();
        ownerJdbc().sql("""
                        INSERT INTO accounts (id, user_id, account_number, type, account_class, normal_side,
                                              currency, status, allow_negative, balance_minor, version, created_at, updated_at)
                        VALUES (:id, :uid, :num, 'CHECKING', 'LIABILITY', 'CREDIT',
                                'MRS', 'ACTIVE', FALSE, :bal, 0, :now, :now)
                        """)
                .param("id", id).param("uid", userId).param("num", acctNum)
                .param("bal", initialBalance).param("now", Timestamp.from(NOW)).update();
        return id;
    }
}
