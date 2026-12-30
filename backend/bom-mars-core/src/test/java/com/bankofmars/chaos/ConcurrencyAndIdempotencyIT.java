package com.bankofmars.chaos;

import static org.assertj.core.api.Assertions.assertThat;

import com.bankofmars.config.BomProperties;
import com.bankofmars.ledger.idempotency.IdempotencyService;
import com.bankofmars.ledger.posting.JournalPoster;
import com.bankofmars.ledger.posting.JournalPoster.JournalLeg;
import com.bankofmars.shared.domain.Currency;
import com.bankofmars.shared.domain.LedgerSide;
import com.bankofmars.shared.domain.ValueDate;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import com.bankofmars.support.BaseIntegrationTest;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Real PostgreSQL 16 adversarial concurrency & idempotency proofs (TEST_STRATEGY.md §3).
 */
class ConcurrencyAndIdempotencyIT extends BaseIntegrationTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-24T17:04:00Z");

    @Test
    void fiftyThreadsOppositeDirectionAndFeeJournalsProduceZeroDeadlocksAndBalancedLedger() throws Exception {
        UUID userId = insertUser("deadlock-" + UUID.randomUUID() + "@mars.local");
        UUID acctA = insertAccount(userId, "MRS-GALE-DL-A-" + UUID.randomUUID().toString().substring(0, 6), 1_000_000L);
        UUID acctB = insertAccount(userId, "MRS-GALE-DL-B-" + UUID.randomUUID().toString().substring(0, 6), 1_000_000L);
        UUID feeAcct = ownerJdbc().sql("SELECT id FROM accounts WHERE account_number = 'MRS-SYS-FEE-INCOME'")
                .query(UUID.class).single();

        JournalPoster poster = new JournalPoster(appJdbc(), new JdbcTemplate(com.bankofmars.support.PostgresTestContainer.appDataSource()));
        ValueDate vd = new ValueDate(LocalDate.of(2026, 12, 24), 54382L, "MTC_1800_V1");

        int threads = 50;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger deadlocks = new AtomicInteger();

        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final boolean aToB = (i % 2 == 0);
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    try {
                        appTx().executeWithoutResult(status -> {
                            UUID from = aToB ? acctA : acctB;
                            UUID to = aToB ? acctB : acctA;
                            poster.postJournal(
                                    UUID.randomUUID(), null, "TRANSFER", UUID.randomUUID(), vd, FIXED_NOW,
                                    List.of(
                                            new JournalLeg(from, LedgerSide.DEBIT, 150L, Currency.MRS),
                                            new JournalLeg(to, LedgerSide.CREDIT, 100L, Currency.MRS),
                                            new JournalLeg(feeAcct, LedgerSide.CREDIT, 50L, Currency.MRS)));
                        });
                        succeeded.incrementAndGet();
                    } catch (Exception e) {
                        if (e.getMessage() != null && e.getMessage().toLowerCase().contains("deadlock")) {
                            deadlocks.incrementAndGet();
                        } else {
                            throw new RuntimeException(e);
                        }
                    }
                    return null;
                }));
            }
            ready.await();
            go.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        }

        assertThat(deadlocks.get()).isZero();
        assertThat(succeeded.get()).isEqualTo(threads);

        Long netImbalance = ownerJdbc().sql("""
                        SELECT COALESCE(SUM(CASE WHEN side = 'CREDIT' THEN amount_minor ELSE -amount_minor END), 0)
                        FROM ledger_entries
                        WHERE currency = 'MRS'
                        """)
                .query(Long.class).single();
        assertThat(netImbalance).isZero();
    }

    @Test
    void tenConcurrentIdenticalIdempotencyKeysAllowExactlyOneClaimAndCrossUserKeysStayIsolated() throws Exception {
        UUID userA = insertUser("idem-a-" + UUID.randomUUID() + "@mars.local");
        UUID userB = insertUser("idem-b-" + UUID.randomUUID() + "@mars.local");
        String sharedKey = UUID.randomUUID().toString();

        var props = new BomProperties(
                new BomProperties.LedgerProperties(1, 1_000_000_000L, 50L, 150L, 150L),
                new BomProperties.DbProperties("3s", "5s"),
                new BomProperties.SettlementProperties(50, 100, 10, 60, List.of(4, 3, 2, 1), "http://localhost:8081", false),
                new BomProperties.AuthProperties("https://test", 900, 30, 5, 15, true, 60, 120),
                new BomProperties.IdempotencyProperties(30, 30),
                new BomProperties.PrngProperties(42L),
                new BomProperties.TracingProperties(1.0));
        IdempotencyService svc = new IdempotencyService(appJdbc(), props, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
        String hash = svc.computeRequestHash("POST", "/api/v1/transfers", "{\"amountMinor\":100}");

        int threads = 10;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger claimed = new AtomicInteger();
        AtomicInteger inProgress = new AtomicInteger();

        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    try {
                        var outcome = svc.claim(userA, sharedKey, "POST", "/api/v1/transfers", hash);
                        if (outcome.claimed()) {
                            claimed.incrementAndGet();
                        }
                    } catch (DomainException ex) {
                        if (ex.getCode() == ErrorCode.IDEMPOTENCY_IN_PROGRESS) {
                            inProgress.incrementAndGet();
                        } else {
                            throw ex;
                        }
                    }
                    return null;
                }));
            }
            ready.await();
            go.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        }

        assertThat(claimed.get()).isEqualTo(1);
        assertThat(inProgress.get()).isEqualTo(threads - 1);

        // User B with the EXACT same UUID key MUST succeed independently (zero cross-user oracle)
        var outcomeB = svc.claim(userB, sharedKey, "POST", "/api/v1/transfers", hash);
        assertThat(outcomeB.claimed()).isTrue();
    }

    private UUID insertUser(String email) {
        UUID id = UUID.randomUUID();
        ownerJdbc().sql("""
                        INSERT INTO users (id, email, password_hash, residence, colony_code, status, created_at, updated_at)
                        VALUES (:id, :email, '$argon2id$test', 'MARS', 'GALE', 'ACTIVE', :now, :now)
                        """)
                .param("id", id)
                .param("email", email)
                .param("now", Timestamp.from(FIXED_NOW))
                .update();
        return id;
    }

    private UUID insertAccount(UUID userId, String acctNum, long initialBalance) {
        UUID id = UUID.randomUUID();
        ownerJdbc().sql("""
                        INSERT INTO accounts (id, user_id, account_number, type, account_class, normal_side,
                                              currency, status, allow_negative, balance_minor, version, created_at, updated_at)
                        VALUES (:id, :uid, :num, 'CHECKING', 'LIABILITY', 'CREDIT',
                                'MRS', 'ACTIVE', FALSE, :bal, 0, :now, :now)
                        """)
                .param("id", id)
                .param("uid", userId)
                .param("num", acctNum)
                .param("bal", initialBalance)
                .param("now", Timestamp.from(FIXED_NOW))
                .update();
        return id;
    }
}
