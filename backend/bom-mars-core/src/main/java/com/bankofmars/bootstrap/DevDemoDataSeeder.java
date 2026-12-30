package com.bankofmars.bootstrap;

import com.bankofmars.audit.AuditLogService;
import com.bankofmars.auth.repo.UserRepository;
import com.bankofmars.auth.token.PasswordHasher;
import com.bankofmars.ledger.account.AccountRepository;
import com.bankofmars.ledger.account.SystemAccountResolver;
import com.bankofmars.ledger.posting.JournalPoster;
import com.bankofmars.ledger.posting.JournalPoster.JournalLeg;
import com.bankofmars.shared.domain.Currency;
import com.bankofmars.shared.domain.LedgerSide;
import com.bankofmars.shared.domain.ValueDate;
import com.bankofmars.time.math.CutoffAssignment;
import com.bankofmars.time.service.TimeAndLinkService;
import com.bankofmars.wire.crypto.Ed25519KeyCodec;
import java.security.KeyPair;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Idempotent dev/demo data seeder gated strictly behind {@code dev} or {@code demo} Spring profiles.
 * Populates demo users across roles/colonies, balanced double-entry accounts (via {@link JournalPoster}),
 * sample transfers across states, a DLQ item, a pending maker-checker approval, a reconciliation run
 * with an open break, signing keys, settlement leg events, and audit records.
 */
@Component
@Profile({"dev", "demo"})
@ConditionalOnProperty(name = "bom.demo.seed-enabled", havingValue = "true", matchIfMissing = true)
public class DevDemoDataSeeder implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(DevDemoDataSeeder.class);

    public static final String DEMO_CUSTOMER_EMAIL = "aria.vance@gale.mars";
    public static final String DEMO_CUSTOMER_2_EMAIL = "kael.thorne@hellas.mars";
    public static final String DEMO_EARTH_CUSTOMER_EMAIL = "elena.rossi@london.earth";
    public static final String DEMO_OPS_EMAIL = "ops@bankofmars.local";
    public static final String DEMO_ADMIN_EMAIL = "admin@bankofmars.local";

    private static final String DEMO_CUSTOMER_PW = "MarsDemoPass!2026";
    private static final String DEMO_OPS_PW = "MarsOpsPass!2026";
    private static final String DEMO_ADMIN_PW = "MarsAdminPass!2026";

    private final JdbcClient jdbc;
    private final UserRepository userRepo;
    private final AccountRepository accountRepo;
    private final SystemAccountResolver systemAccounts;
    private final JournalPoster journalPoster;
    private final PasswordHasher passwordHasher;
    private final TimeAndLinkService timeAndLink;
    private final AuditLogService auditLog;
    private final Clock clock;

    public DevDemoDataSeeder(
            JdbcClient jdbc,
            UserRepository userRepo,
            AccountRepository accountRepo,
            SystemAccountResolver systemAccounts,
            JournalPoster journalPoster,
            PasswordHasher passwordHasher,
            TimeAndLinkService timeAndLink,
            AuditLogService auditLog,
            Clock clock) {
        this.jdbc = jdbc;
        this.userRepo = userRepo;
        this.accountRepo = accountRepo;
        this.systemAccounts = systemAccounts;
        this.journalPoster = journalPoster;
        this.passwordHasher = passwordHasher;
        this.timeAndLink = timeAndLink;
        this.auditLog = auditLog;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (userRepo.existsByEmail(DEMO_CUSTOMER_EMAIL)) {
            LOG.info("Demo seed already present ({}); skipping.", DEMO_CUSTOMER_EMAIL);
            return;
        }

        Instant now = clock.instant();
        CutoffAssignment cutoff = timeAndLink.assignValueDate(now);
        ValueDate vd = new ValueDate(cutoff.earthValueDate(), cutoff.msdValueDate(), cutoff.cutoffRuleVersion());

        // 1. Seed demo users
        UUID ariaId = createUser(DEMO_CUSTOMER_EMAIL, "+14155550101", DEMO_CUSTOMER_PW, "MARS", "GALE", List.of("CUSTOMER"), now);
        UUID kaelId = createUser(DEMO_CUSTOMER_2_EMAIL, "+14155550102", DEMO_CUSTOMER_PW, "MARS", "HELLAS", List.of("CUSTOMER"), now);
        UUID elenaId = createUser(DEMO_EARTH_CUSTOMER_EMAIL, "+442079460105", DEMO_CUSTOMER_PW, "EARTH", null, List.of("CUSTOMER"), now);
        UUID opsId = createUser(DEMO_OPS_EMAIL, "+14155550103", DEMO_OPS_PW, "MARS", "OLYMPUS", List.of("OPS", "CUSTOMER"), now);
        UUID adminId = createUser(DEMO_ADMIN_EMAIL, "+14155550104", DEMO_ADMIN_PW, "MARS", "GALE", List.of("ADMIN", "OPS", "AUDITOR", "CUSTOMER"), now);

        // 2. Seed customer accounts & initial balanced issuance journals (DR ISSUANCE? No: ISSUANCE is CREDIT-normal;
        //    use RESERVE_BACKING_UNI (ASSET/DEBIT) DEBIT -> Customer CHECKING/SAVINGS (LIABILITY/CREDIT))
        UUID reserveUni = systemAccounts.resolveSystemAccountId("RESERVE_BACKING_UNI", "UNI");
        UUID ariaChecking = openFundedAccount(ariaId, "UNI-GALE-DEMO-0001", "CHECKING", 2_500_000L, reserveUni, vd, now);
        UUID ariaSavings = openFundedAccount(ariaId, "UNI-GALE-DEMO-0002", "SAVINGS", 10_000_000L, reserveUni, vd, now);
        UUID kaelChecking = openFundedAccount(kaelId, "UNI-HELLAS-DEMO-0001", "CHECKING", 1_850_000L, reserveUni, vd, now);
        openFundedAccount(elenaId, "UNI-EARTH-DEMO-0001", "CHECKING", 1_200_000L, reserveUni, vd, now);

        // Funding instruments for E2M demo
        accountRepo.insertFundingInstrument(
                UUID.randomUUID(), ariaId, "BANK_ACCOUNT",
                "demo-ext-hash-aria-usd-4482", "USD-****-4482", Currency.USD, now);
        accountRepo.insertFundingInstrument(
                UUID.randomUUID(), elenaId, "BANK_ACCOUNT",
                "demo-ext-hash-elena-gbp-7712", "GBP-****-7712", Currency.GBP, now);
        accountRepo.insertFundingInstrument(
                UUID.randomUUID(), elenaId, "BANK_ACCOUNT",
                "demo-ext-hash-elena-usd-9024", "USD-****-9024", Currency.USD, now);

        // 3. Seed signing keys (ADR-008)
        seedSigningKey("mars-ed25519-2026-q4", "MARS", "ACTIVE", now.minus(Duration.ofDays(10)), now.plus(Duration.ofDays(90)), now);
        seedSigningKey("earth-ed25519-2026-q4", "EARTH", "ACTIVE", now.minus(Duration.ofDays(10)), now.plus(Duration.ofDays(90)), now);
        seedSigningKey("mars-ed25519-2026-q3", "MARS", "VERIFY_ONLY", now.minus(Duration.ofDays(90)), now.plus(Duration.ofDays(25)), now);

        // 4. Seed representative transfers + settlement_leg_events + one DLQ entry
        UUID tSettledM2m = insertSampleTransfer(
                ariaId, "MARS_TO_MARS", "INTERNAL", "SETTLED",
                ariaChecking, kaelChecking, null,
                125_000L, 50L, "UNI", 125_000L, "UNI",
                vd, "demo-m2m-1", now.minus(Duration.ofDays(4)), now.minus(Duration.ofDays(4)).plusSeconds(2));
        UUID tSettledM2e = insertSampleTransfer(
                ariaId, "MARS_TO_EARTH", "INTERPLANETARY", "SETTLED",
                ariaChecking, null, "GB-****-8841",
                450_000L, 150L, "UNI", 450_000L, "USD",
                vd, "demo-m2e-1", now.minus(Duration.ofDays(2)), now.minus(Duration.ofDays(2)).plusSeconds(612));
        UUID tQueuedM2e = insertSampleTransfer(
                kaelId, "MARS_TO_EARTH", "INTERPLANETARY", "QUEUED_FOR_EARTH",
                kaelChecking, null, "US-****-3310",
                88_000L, 150L, "UNI", 88_000L, "USD",
                vd, "demo-m2e-2", now.minus(Duration.ofMinutes(25)), null);
        UUID tDlqM2e = insertSampleTransfer(
                kaelId, "MARS_TO_EARTH", "INTERPLANETARY", "DEAD_LETTER",
                kaelChecking, null, "GB-****-9902",
                32_000L, 150L, "UNI", 32_000L, "USD",
                vd, "demo-m2e-dlq", now.minus(Duration.ofHours(6)), null);
        jdbc.sql("UPDATE transfers SET failure_code = 'WIRE_TRANSPORT_ERROR' WHERE id = :id")
                .param("id", tDlqM2e).update();

        insertSettlementRow(tSettledM2e, "MARS_TO_EARTH", "SETTLED", 20, 1, "bom-demo-m2e-1", null, now.minus(Duration.ofDays(2)));
        insertSettlementRow(tQueuedM2e, "MARS_TO_EARTH", "QUEUED_FOR_EARTH", 30, 0, "bom-demo-m2e-2", null, now.minus(Duration.ofMinutes(25)));
        insertSettlementRow(tDlqM2e, "MARS_TO_EARTH", "DEAD_LETTER", 50, 10, "bom-demo-m2e-dlq", "WIRE_TRANSPORT_ERROR", now.minus(Duration.ofHours(6)));

        insertLegEvent(tSettledM2e, 1, "MARS_TO_EARTH_LEG", 488_540L, 146_460_000L, 488_540L, "UP", false, vd.msdValueDate(), now.minus(Duration.ofDays(2)));
        insertLegEvent(tSettledM2e, 1, "SETTLEMENT_TOTAL", 612_100L, 146_460_000L, 488_540L, "UP", false, vd.msdValueDate(), now.minus(Duration.ofDays(2)));
        insertLegEvent(tDlqM2e, 10, "MARS_TO_EARTH_LEG", 1_240_000L, 146_460_000L, 488_540L, "DEGRADED", true, vd.msdValueDate(), now.minus(Duration.ofHours(6)));

        // 5. Seed a pending maker-checker approval (created by opsId so adminId can approve/reject)
        UUID dlqSettlementId = jdbc.sql("SELECT id FROM earth_settlements WHERE transfer_id = :tid")
                .param("tid", tDlqM2e).query(UUID.class).single();
        jdbc.sql("""
                        INSERT INTO maker_checker_approvals (
                            id, action_type, target_type, target_id, payload,
                            maker_id, maker_reason, status, expires_at, created_at
                        ) VALUES (
                            :id, 'DLQ_RETRY', 'EARTH_SETTLEMENT', :target, CAST('{"demo":true}' AS jsonb),
                            :maker, 'Transient DSN relay timeout resolved; requesting four-eyes DLQ replay.',
                            'PENDING', :exp, :now
                        )
                        """)
                .param("id", UUID.randomUUID())
                .param("target", dlqSettlementId.toString())
                .param("maker", opsId)
                .param("exp", Timestamp.from(now.plus(Duration.ofHours(24))))
                .param("now", Timestamp.from(now.minus(Duration.ofMinutes(15))))
                .update();

        // 6. Seed a reconciliation run + open break for Ops console demo
        UUID runId = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO reconciliation_runs (
                            id, as_of_mars_msd, as_of_earth_utc,
                            mars_clearing_out_minor, mars_clearing_in_minor,
                            earth_reported_out_minor, earth_reported_in_minor,
                            in_flight_m2e_minor, in_flight_e2m_minor,
                            unreconciled_suspense, lag_sols, status, certificate_hash, created_at
                        ) VALUES (
                            :id, :msd, :now,
                            120000, 0, 88000, 0,
                            120000, 0, 0, 0, 'BREAK_DETECTED', 'demo-recon-cert-sha256-0001', :now
                        )
                        """)
                .param("id", runId)
                .param("msd", vd.msdValueDate())
                .param("now", Timestamp.from(now.minus(Duration.ofHours(1))))
                .update();

        jdbc.sql("""
                        INSERT INTO reconciliation_breaks (
                            id, run_id, transfer_id, taxonomy, delta_minor, currency, status, sla_due_at, created_at
                        ) VALUES (
                            :id, :runId, :tid, 'TIMING', 32000, 'UNI', 'OPEN', :sla, :now
                        )
                        """)
                .param("id", UUID.randomUUID())
                .param("runId", runId)
                .param("tid", tDlqM2e)
                .param("sla", Timestamp.from(now.plus(Duration.ofHours(20))))
                .param("now", Timestamp.from(now.minus(Duration.ofHours(1))))
                .update();

        // 7. Seed immutable audit entries
        auditLog.record(adminId, "ADMIN", "DEMO_SEED_INITIALIZED", "SYSTEM", "demo-bootstrap",
                null, Map.of("users", 4, "accounts", 3, "transfers", 4),
                "Seeded Bank of Mars dev/demo environment", vd.msdValueDate(), now);
        auditLog.record(opsId, "OPS", "APPROVAL_CREATED_DLQ_RETRY", "EARTH_SETTLEMENT", dlqSettlementId.toString(),
                null, Map.of("status", "PENDING"),
                "Transient DSN relay timeout resolved; requesting four-eyes DLQ replay.", vd.msdValueDate(), now);
        auditLog.record(ariaId, "CUSTOMER", "TRANSFER_M2M_SETTLED", "TRANSFER", tSettledM2m.toString(),
                null, Map.of("status", "SETTLED", "amountMinor", 125000L),
                "Demo Mars-to-Mars instant transfer", vd.msdValueDate(), now.minus(Duration.ofDays(4)));

        LOG.info("Seeded Bank of Mars dev/demo accounts (ARIA={}, OPS={}, ADMIN={}).",
                DEMO_CUSTOMER_EMAIL, DEMO_OPS_EMAIL, DEMO_ADMIN_EMAIL);
    }

    private UUID createUser(
            String email, String phone, String rawPassword, String residence, String colony, List<String> roles, Instant now) {
        UUID id = userRepo.insertUser(email, phone, passwordHasher.hash(rawPassword), residence, colony, null, "ACTIVE", now);
        for (String role : roles) {
            userRepo.grantRole(id, role, null, now);
        }
        return id;
    }

    private UUID openFundedAccount(
            UUID userId, String acctNum, String type, long initialBalanceMinor, UUID reserveUni, ValueDate vd, Instant now) {
        UUID id = UUID.randomUUID();
        accountRepo.insertCustomerAccount(id, userId, acctNum, type, Currency.UNI, now);
        journalPoster.postJournal(
                UUID.randomUUID(), null, "ISSUANCE", id, vd, now,
                List.of(
                        new JournalLeg(reserveUni, LedgerSide.DEBIT, initialBalanceMinor, Currency.UNI),
                        new JournalLeg(id, LedgerSide.CREDIT, initialBalanceMinor, Currency.UNI)));
        return id;
    }

    private void seedSigningKey(String keyId, String planet, String status, Instant validFrom, Instant verifyUntil, Instant now) {
        KeyPair kp = Ed25519KeyCodec.generateKeyPair();
        String pubB64 = Ed25519KeyCodec.encodePublicKey(kp.getPublic());
        jdbc.sql("""
                        INSERT INTO signing_keys (
                            key_id, owner_planet, algorithm, public_key_b64, status, valid_from, verify_until, created_at
                        ) VALUES (
                            :id, :planet, 'Ed25519', :pub, :status, :vf, :vu, :now
                        ) ON CONFLICT (key_id) DO NOTHING
                        """)
                .param("id", keyId)
                .param("planet", planet)
                .param("pub", pubB64)
                .param("status", status)
                .param("vf", Timestamp.from(validFrom))
                .param("vu", Timestamp.from(verifyUntil))
                .param("now", Timestamp.from(now))
                .update();
    }

    private UUID insertSampleTransfer(
            UUID initiatedBy, String direction, String kind, String status,
            UUID fromAcct, UUID toAcct, String toEarthMasked,
            long amountMinor, long feeMinor, String currency, Long settleMinor, String settleCurr,
            ValueDate vd, String idemKey, Instant createdAt, Instant settledAt) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO transfers (
                            id, initiated_by, direction, kind, status,
                            from_account_id, to_account_id, to_earth_account_token, to_earth_masked,
                            amount_minor, fee_minor, currency, settlement_amount_minor, settlement_currency, fx_rate,
                            value_date, msd_value_date, cutoff_rule_version, idempotency_key,
                            created_at, settled_at, updated_at
                        ) VALUES (
                            :id, :uid, :dir, :kind, :status,
                            :fromId, :toId, :tok, :masked,
                            :amt, :fee, :curr, :sAmt, :sCurr, 1.00000000,
                            :vd, :msd, :rule, :idem,
                            :created, :settled, :created
                        )
                        """)
                .param("id", id)
                .param("uid", initiatedBy)
                .param("dir", direction)
                .param("kind", kind)
                .param("status", status)
                .param("fromId", fromAcct)
                .param("toId", toAcct)
                .param("tok", "MARS_TO_EARTH".equals(direction) ? "tok_demo_" + idemKey : null)
                .param("masked", toEarthMasked)
                .param("amt", amountMinor)
                .param("fee", feeMinor)
                .param("curr", currency)
                .param("sAmt", settleMinor)
                .param("sCurr", settleCurr)
                .param("vd", Date.valueOf(vd.earthDate()))
                .param("msd", vd.msdValueDate())
                .param("rule", vd.cutoffRuleVersion())
                .param("idem", idemKey)
                .param("created", Timestamp.from(createdAt))
                .param("settled", settledAt == null ? null : Timestamp.from(settledAt))
                .update();
        return id;
    }

    private void insertSettlementRow(
            UUID transferId, String direction, String state, int priority, int attempts,
            String earthRef, String lastError, Instant createdAt) {
        jdbc.sql("""
                        INSERT INTO earth_settlements (
                            id, transfer_id, direction, state, priority, priority_verified,
                            attempts, max_attempts, next_retry_at, earth_ref, last_error,
                            distance_km, modelled_owlt_ms, created_at, updated_at
                        ) VALUES (
                            :id, :tid, :dir, :state, :prio, TRUE,
                            :att, 10, :now, :ref, :err,
                            146460000, 488540, :now, :now
                        )
                        """)
                .param("id", UUID.randomUUID())
                .param("tid", transferId)
                .param("dir", direction)
                .param("state", state)
                .param("prio", priority)
                .param("att", attempts)
                .param("ref", earthRef)
                .param("err", lastError)
                .param("now", Timestamp.from(createdAt))
                .update();
    }

    private void insertLegEvent(
            UUID transferId, int attempt, String leg, long latencyMs, long distKm,
            long owltMs, String linkStatus, boolean isSpike, long msd, Instant recordedAt) {
        jdbc.sql("""
                        INSERT INTO settlement_leg_events (
                            id, transfer_id, attempt_number, leg, latency_ms,
                            distance_km, modelled_light_time_ms, link_status, is_spike, msd_date, recorded_at
                        ) VALUES (
                            :id, :tid, :att, :leg, :lat, :dist, :owlt, :status, :spike, :msd, :now
                        ) ON CONFLICT (transfer_id, attempt_number, leg) DO NOTHING
                        """)
                .param("id", UUID.randomUUID())
                .param("tid", transferId)
                .param("att", attempt)
                .param("leg", leg)
                .param("lat", latencyMs)
                .param("dist", distKm)
                .param("owlt", owltMs)
                .param("status", linkStatus)
                .param("spike", isSpike)
                .param("msd", msd)
                .param("now", Timestamp.from(recordedAt))
                .update();
    }
}
