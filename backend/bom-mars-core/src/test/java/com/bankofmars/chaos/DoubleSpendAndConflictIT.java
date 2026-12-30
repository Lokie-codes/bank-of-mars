package com.bankofmars.chaos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bankofmars.audit.AuditLogService;
import com.bankofmars.audit.MakerCheckerService;
import com.bankofmars.compliance.privacy.TransferNotesService;
import com.bankofmars.config.BomProperties;
import com.bankofmars.ledger.idempotency.IdempotencyService;
import com.bankofmars.ledger.posting.JournalPoster;
import com.bankofmars.ledger.posting.JournalPoster.JournalLeg;
import com.bankofmars.shared.domain.Currency;
import com.bankofmars.shared.domain.LedgerSide;
import com.bankofmars.shared.domain.TransferDirection;
import com.bankofmars.shared.domain.ValueDate;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import com.bankofmars.support.BaseIntegrationTest;
import com.bankofmars.support.PostgresTestContainer;
import com.bankofmars.time.repo.ConjunctionCalendarRepository;
import com.bankofmars.time.service.TimeAndLinkService;
import com.bankofmars.transfer.quote.QuoteService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Destructive & adversarial PostgreSQL 16 integration tests:
 * double-spend drain race, idempotency conflict/lease recovery, quotes, maker-checker four-eyes,
 * audit immutability, and encrypted GDPR-erasable transfer notes.
 */
class DoubleSpendAndConflictIT extends BaseIntegrationTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-24T17:04:00Z");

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
    void thirtyConcurrentDoubleSpendAttemptsDrainExactlyNineAndNeverGoNegative() throws Exception {
        UUID userId = insertUser("drain-" + UUID.randomUUID() + "@mars.local");
        // Starting balance: 10,000 minor. Each debit: 1,000 amount + 50 fee = 1,050 total.
        // Floor(10,000 / 1,050) = 9 successes, remainder = 550.
        UUID victim = insertAccount(userId, "UNI-GALE-DS-" + UUID.randomUUID().toString().substring(0, 6), 10_000L);
        UUID dest = insertAccount(userId, "UNI-GALE-TO-" + UUID.randomUUID().toString().substring(0, 6), 0L);
        UUID feeAcct = ownerJdbc().sql("SELECT id FROM accounts WHERE account_number = 'UNI-SYS-FEE-INCOME'")
                .query(UUID.class).single();

        JournalPoster poster = new JournalPoster(appJdbc(), new JdbcTemplate(PostgresTestContainer.appDataSource()));
        ValueDate vd = new ValueDate(LocalDate.of(2026, 12, 24), 54382L, "MTC_1800_V1");

        int threads = 30;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger insufficient = new AtomicInteger();

        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    try {
                        appTx().executeWithoutResult(status -> poster.postJournal(
                                UUID.randomUUID(), null, "TRANSFER", UUID.randomUUID(), vd, FIXED_NOW,
                                List.of(
                                        new JournalLeg(victim, LedgerSide.DEBIT, 1_050L, Currency.UNI),
                                        new JournalLeg(dest, LedgerSide.CREDIT, 1_000L, Currency.UNI),
                                        new JournalLeg(feeAcct, LedgerSide.CREDIT, 50L, Currency.UNI))));
                        succeeded.incrementAndGet();
                    } catch (DomainException ex) {
                        if (ex.getCode() == ErrorCode.INSUFFICIENT_FUNDS) {
                            insufficient.incrementAndGet();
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

        assertThat(succeeded.get()).isEqualTo(9);
        assertThat(insufficient.get()).isEqualTo(21);

        Long victimBal = ownerJdbc().sql("SELECT balance_minor FROM accounts WHERE id = :id")
                .param("id", victim).query(Long.class).single();
        Long destBal = ownerJdbc().sql("SELECT balance_minor FROM accounts WHERE id = :id")
                .param("id", dest).query(Long.class).single();
        assertThat(victimBal).isEqualTo(550L);
        assertThat(destBal).isEqualTo(9_000L);

        Long netImbalance = ownerJdbc().sql("""
                        SELECT COALESCE(SUM(CASE WHEN side = 'CREDIT' THEN amount_minor ELSE -amount_minor END), 0)
                        FROM ledger_entries WHERE currency = 'UNI'
                        """)
                .query(Long.class).single();
        assertThat(netImbalance).isZero();
    }

    @Test
    void idempotencyDetectsConflictingPayloadAndRecoversExpiredLease() {
        UUID userId = insertUser("idem-conflict-" + UUID.randomUUID() + "@mars.local");
        String key = UUID.randomUUID().toString();
        IdempotencyService svc = new IdempotencyService(appJdbc(), props(), Clock.fixed(FIXED_NOW, ZoneOffset.UTC));

        String hash1 = svc.computeRequestHash("POST", "/api/v1/transfers", "{\"amount\":100}");
        String hash2 = svc.computeRequestHash("POST", "/api/v1/transfers", "{\"amount\":999}");

        assertThat(svc.claim(userId, key, "POST", "/api/v1/transfers", hash1).claimed()).isTrue();

        // Conflicting payload attack with same Idempotency-Key -> 409 IDEMPOTENCY_CONFLICT
        assertThatThrownBy(() -> svc.claim(userId, key, "POST", "/api/v1/transfers", hash2))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.IDEMPOTENCY_CONFLICT);

        // Same payload while lease active -> 409 IDEMPOTENCY_IN_PROGRESS
        assertThatThrownBy(() -> svc.claim(userId, key, "POST", "/api/v1/transfers", hash1))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.IDEMPOTENCY_IN_PROGRESS);

        // Advance past 30s lease -> stale attempt can be atomically reclaimed
        IdempotencyService laterSvc = new IdempotencyService(
                appJdbc(), props(), Clock.fixed(FIXED_NOW.plusSeconds(31), ZoneOffset.UTC));
        assertThat(laterSvc.claim(userId, key, "POST", "/api/v1/transfers", hash1).claimed()).isTrue();

        // Complete and verify replay returns exact saved body
        laterSvc.completeInCurrentTx(userId, key, 201, "{\"status\":\"SETTLED\"}");
        var replay = laterSvc.claim(userId, key, "POST", "/api/v1/transfers", hash1);
        assertThat(replay.claimed()).isFalse();
        assertThat(replay.replayStatus()).isEqualTo(201);
        assertThat(replay.replayBodyJson()).contains("SETTLED");

        // releaseOnFailure only deletes IN_PROGRESS rows, never COMPLETED rows
        laterSvc.releaseOnFailure(userId, key);
        assertThat(laterSvc.find(userId, key)).isPresent();
    }

    @Test
    void quoteEnforcesOwnershipSingleUseAndFiveMinuteExpiry() {
        UUID alice = insertUser("quote-a-" + UUID.randomUUID() + "@mars.local");
        UUID bob = insertUser("quote-b-" + UUID.randomUUID() + "@mars.local");
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        TimeAndLinkService timeSvc = new TimeAndLinkService(clock, new ConjunctionCalendarRepository(appJdbc()));
        QuoteService quotes = new QuoteService(appJdbc(), timeSvc, props(), clock);

        var q = quotes.createQuote(alice, TransferDirection.MARS_TO_EARTH, Currency.UNI, Currency.USD, 15_000L);
        assertThat(q.feeMinor()).isEqualTo(150L);
        assertThat(q.settlementMinor()).isEqualTo(15_000L);

        // Cross-user consumption denied
        assertThatThrownBy(() -> appTx().execute(s -> quotes.requireAndConsumeQuote(q.quoteId(), bob, TransferDirection.MARS_TO_EARTH)))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.FORBIDDEN);

        // Direction mismatch denied
        assertThatThrownBy(() -> appTx().execute(s -> quotes.requireAndConsumeQuote(q.quoteId(), alice, TransferDirection.EARTH_TO_MARS)))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.VALIDATION_FAILED);

        // Valid consumption succeeds once, replay fails
        var consumed = appTx().execute(s -> quotes.requireAndConsumeQuote(q.quoteId(), alice, TransferDirection.MARS_TO_EARTH));
        assertThat(consumed).isNotNull();
        assertThatThrownBy(() -> appTx().execute(s -> quotes.requireAndConsumeQuote(q.quoteId(), alice, TransferDirection.MARS_TO_EARTH)))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.ILLEGAL_STATE_TRANSITION);

        // Expired quote rejected
        var qExp = quotes.createQuote(alice, TransferDirection.MARS_TO_EARTH, Currency.UNI, Currency.USD, 5_000L);
        QuoteService laterQuotes = new QuoteService(appJdbc(), timeSvc, props(), Clock.fixed(FIXED_NOW.plus(Duration.ofMinutes(6)), ZoneOffset.UTC));
        assertThatThrownBy(() -> appTx().execute(s -> laterQuotes.requireAndConsumeQuote(qExp.quoteId(), alice, TransferDirection.MARS_TO_EARTH)))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.QUOTE_EXPIRED);
    }

    @Test
    void makerCheckerEnforcesFourEyesInvokesHandlerAndAuditRemainsImmutable() {
        UUID maker = insertUser("maker-" + UUID.randomUUID() + "@mars.local");
        UUID checker = insertUser("checker-" + UUID.randomUUID() + "@mars.local");
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        AuditLogService audit = new AuditLogService(appJdbc(), new ObjectMapper());
        MakerCheckerService mc = new MakerCheckerService(appJdbc(), audit, new ObjectMapper(), clock);

        AtomicBoolean handlerCalled = new AtomicBoolean(false);
        mc.registerApprovalHandler("DLQ_RETRY", rec -> handlerCalled.set(true));

        var pending = mc.createPending("DLQ_RETRY", "EARTH_SETTLEMENT", "tx-1", Map.of("k", "v"), maker, "Needs four-eyes review", 54382L);
        assertThat(pending.status()).isEqualTo("PENDING");

        // Self-approval forbidden!
        assertThatThrownBy(() -> mc.decide(pending.id(), maker, "APPROVE", "Self approve attempt", 54382L))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.FORBIDDEN);
        assertThat(handlerCalled.get()).isFalse();

        // Distinct checker approves -> handler fires
        var approved = mc.decide(pending.id(), checker, "APPROVE", "Verified by second officer", 54382L);
        assertThat(approved.status()).isEqualTo("APPROVED");
        assertThat(handlerCalled.get()).isTrue();

        // Second decision on already-decided approval rejected
        assertThatThrownBy(() -> mc.decide(pending.id(), checker, "REJECT", "Too late to reject", 54382L))
                .isInstanceOf(DomainException.class)
                .extracting("code").isEqualTo(ErrorCode.ILLEGAL_STATE_TRANSITION);

        // Audit table is immutable for bom_app
        assertThatThrownBy(() -> appJdbc().sql("UPDATE audit_log SET reason = 'tampered'").update())
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
    }

    @Test
    void transferNotesEncryptsWithAesGcmAndSupportsGdprErasure() {
        UUID userId = insertUser("notes-" + UUID.randomUUID() + "@mars.local");
        UUID acctId = insertAccount(userId, "UNI-GALE-NT-" + UUID.randomUUID().toString().substring(0, 6), 10_000L);
        UUID toAcctId = insertAccount(userId, "UNI-GALE-NR-" + UUID.randomUUID().toString().substring(0, 6), 0L);
        UUID transferId = UUID.randomUUID();
        ownerJdbc().sql("""
                        INSERT INTO transfers (
                            id, initiated_by, direction, kind, status, from_account_id, to_account_id,
                            amount_minor, fee_minor, currency, value_date, msd_value_date,
                            cutoff_rule_version, idempotency_key, created_at, updated_at
                        ) VALUES (
                            :id, :uid, 'MARS_TO_MARS', 'INTERNAL', 'SETTLED', :acct, :toAcct,
                            100, 0, 'UNI', :vd, 54382, 'MTC_1800_V1', :idem, :now, :now
                        )
                        """)
                .param("id", transferId)
                .param("uid", userId)
                .param("acct", acctId)
                .param("toAcct", toAcctId)
                .param("vd", java.sql.Date.valueOf(LocalDate.of(2026, 12, 24)))
                .param("idem", "note-test-" + transferId)
                .param("now", Timestamp.from(FIXED_NOW))
                .update();

        TransferNotesService notes = new TransferNotesService(appJdbc());
        notes.saveEncryptedNote(transferId, "Habitat dome oxygen invoice #42", FIXED_NOW);
        assertThat(notes.readDecryptedNote(transferId)).contains("Habitat dome oxygen invoice #42");

        // Stored bytes must NOT contain plaintext
        byte[] raw = ownerJdbc().sql("SELECT note_enc FROM transfer_notes WHERE transfer_id = :id")
                .param("id", transferId).query(byte[].class).single();
        assertThat(new String(raw)).doesNotContain("Habitat dome");

        // GDPR erase nulls ciphertext without mutating transfer row
        notes.eraseNote(transferId, FIXED_NOW.plusSeconds(60));
        assertThat(notes.readDecryptedNote(transferId)).isEmpty();
        assertThat(ownerJdbc().sql("SELECT status FROM transfers WHERE id = :id")
                .param("id", transferId).query(String.class).single()).isEqualTo("SETTLED");
    }

    private UUID insertUser(String email) {
        UUID id = UUID.randomUUID();
        ownerJdbc().sql("""
                        INSERT INTO users (id, email, password_hash, residence, colony_code, status, created_at, updated_at)
                        VALUES (:id, :email, '$argon2id$test', 'MARS', 'GALE', 'ACTIVE', :now, :now)
                        """)
                .param("id", id).param("email", email).param("now", Timestamp.from(FIXED_NOW)).update();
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
                .param("bal", initialBalance).param("now", Timestamp.from(FIXED_NOW)).update();
        return id;
    }
}
