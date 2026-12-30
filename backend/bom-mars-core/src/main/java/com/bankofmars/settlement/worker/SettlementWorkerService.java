package com.bankofmars.settlement.worker;

import com.bankofmars.compliance.sanctions.SanctionsScreeningService;
import com.bankofmars.config.BomProperties;
import com.bankofmars.time.math.EphemerisSnapshot;
import com.bankofmars.time.service.TimeAndLinkService;
import com.bankofmars.wire.crypto.Ed25519KeyCodec;
import com.bankofmars.wire.crypto.Ed25519Signer;
import com.bankofmars.wire.envelope.Planet;
import com.bankofmars.wire.envelope.WireEnvelope;
import com.bankofmars.wire.envelope.WireEnvelopeCodec;
import com.bankofmars.wire.envelope.WireMessageKind;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.security.KeyPair;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.random.RandomGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Interplanetary settlement queue worker (ADR-003, ADR-008, ADR-009):
 * - {@code FOR UPDATE SKIP LOCKED} claiming with weighted round-robin anti-starvation (4:3:2:1)
 * - Lease heartbeat & expired-lease reaper ({@code locked_until < now()})
 * - Moratorium gate + {@code T0_PRE_DRAIN_RESCREEN} sanctions check on lift
 * - Exponential backoff + seeded jitter; {@code max_attempts=10 -> DEAD_LETTER}
 * - Ed25519-signed canonical WireEnvelope v1
 * - Records {@code settlement_leg_events} + Prometheus low-cardinality metrics
 */
@Service
public class SettlementWorkerService {

    private static final Logger LOG = LoggerFactory.getLogger(SettlementWorkerService.class);
    private static final int[] TIER_ORDER = {10, 20, 30, 50};

    public record ClaimedSettlement(
            UUID id,
            UUID transferId,
            long messageSeq,
            String direction,
            int priority,
            int attempts,
            int maxAttempts,
            String earthRef,
            long amountMinor,
            String currency,
            String settlementCurrency,
            String fxRate,
            String toEarthToken,
            UUID initiatedBy
    ) {}

    private final JdbcClient jdbc;
    private final TimeAndLinkService timeAndLink;
    private final SanctionsScreeningService sanctions;
    private final BomProperties.SettlementProperties props;
    private final Clock clock;
    private final RandomGenerator random;
    private final MeterRegistry meterRegistry;
    private final KeyPair workerKeyPair;
    private final String workerKeyId;
    private final String workerId = "mars-worker-" + UUID.randomUUID().toString().substring(0, 8);
    private int cycleCursor = 0;

    public SettlementWorkerService(
            JdbcClient jdbc,
            TimeAndLinkService timeAndLink,
            SanctionsScreeningService sanctions,
            BomProperties properties,
            Clock clock,
            RandomGenerator random,
            MeterRegistry meterRegistry) {
        this(jdbc, timeAndLink, sanctions, properties, clock, random, meterRegistry,
                "mars-ed25519-2026-q4", "", "");
    }

    @Autowired
    public SettlementWorkerService(
            JdbcClient jdbc,
            TimeAndLinkService timeAndLink,
            SanctionsScreeningService sanctions,
            BomProperties properties,
            Clock clock,
            RandomGenerator random,
            MeterRegistry meterRegistry,
            @Value("${mars.wire.key-id:mars-ed25519-2026-q4}") String workerKeyId,
            @Value("${mars.wire.private-key-b64:}") String privateKeyB64,
            @Value("${mars.wire.public-key-b64:}") String publicKeyB64) {
        this.jdbc = jdbc;
        this.timeAndLink = timeAndLink;
        this.sanctions = sanctions;
        this.props = properties.settlement();
        this.clock = clock;
        this.random = random;
        this.meterRegistry = meterRegistry;
        this.workerKeyId = (workerKeyId == null || workerKeyId.isBlank()) ? "mars-ed25519-2026-q4" : workerKeyId.trim();
        if (privateKeyB64 != null && !privateKeyB64.isBlank()
                && publicKeyB64 != null && !publicKeyB64.isBlank()) {
            this.workerKeyPair = new KeyPair(
                    Ed25519KeyCodec.decodePublicKey(publicKeyB64.trim()),
                    Ed25519KeyCodec.decodePrivateKey(privateKeyB64.trim()));
            LOG.info("Loaded configured Ed25519 wire signing key keyId={}", this.workerKeyId);
        } else {
            this.workerKeyPair = Ed25519KeyCodec.generateKeyPair();
            LOG.warn("Using ephemeral in-memory Ed25519 wire key keyId={}; configure MARS_WIRE_PRIVATE_KEY_B64 & MARS_WIRE_PUBLIC_KEY_B64 in production", this.workerKeyId);
        }
    }

    /**
     * Weighted round-robin anti-starvation priority picker (default 4:3:2:1 across tiers 10/20/30/50).
     */
    public synchronized int nextPriorityTier() {
        List<Integer> weights = props.tierWeights();
        int total = weights.stream().mapToInt(Integer::intValue).sum();
        int pos = Math.floorMod(cycleCursor++, total);
        int running = 0;
        for (int i = 0; i < TIER_ORDER.length; i++) {
            running += weights.get(i);
            if (pos < running) {
                return TIER_ORDER[i];
            }
        }
        return 50;
    }

    /** Reclaims expired {@code IN_TRANSIT} leases back to {@code RETRYING}. */
    @Transactional
    public int reapExpiredLeases() {
        Instant now = clock.instant();
        int reclaimed = jdbc.sql("""
                        UPDATE earth_settlements
                        SET state = 'RETRYING',
                            locked_by = NULL,
                            locked_until = NULL,
                            next_retry_at = :now,
                            last_error = 'LEASE_EXPIRED_RECLAIMED',
                            updated_at = :now
                        WHERE state = 'IN_TRANSIT'
                          AND locked_until IS NOT NULL
                          AND locked_until < :now
                        """)
                .param("now", Timestamp.from(now))
                .update();
        if (reclaimed > 0) {
            LOG.info("Reclaimed {} expired settlement leases", reclaimed);
        }
        return reclaimed;
    }

    /** Claims one batch of ready rows using SKIP LOCKED, respecting solar conjunction moratorium. */
    @Transactional
    public List<ClaimedSettlement> claimBatch(int maxItems) {
        Instant now = clock.instant();
        if (timeAndLink.isMoratoriumActive(now)) {
            return List.of();
        }
        int targetTier = nextPriorityTier();
        Instant lockUntil = now.plusSeconds(props.leaseSeconds());

        // Prefer target tier for anti-starvation fairness, falling back to any ready tier (work-conserving)
        List<ClaimedSettlement> rows = queryClaimable(now, targetTier, maxItems);
        if (rows.isEmpty()) {
            rows = queryClaimable(now, null, maxItems);
        }

        for (ClaimedSettlement row : rows) {
            jdbc.sql("""
                            UPDATE earth_settlements
                            SET state = 'IN_TRANSIT',
                                locked_by = :worker,
                                locked_until = :lockUntil,
                                attempts = attempts + 1,
                                departed_at = COALESCE(departed_at, :now),
                                updated_at = :now
                            WHERE id = :id
                            """)
                    .param("worker", workerId)
                    .param("lockUntil", Timestamp.from(lockUntil))
                    .param("now", Timestamp.from(now))
                    .param("id", row.id())
                    .update();
            jdbc.sql("UPDATE transfers SET status = 'IN_TRANSIT', updated_at = :now WHERE id = :tid AND status IN ('QUEUED_FOR_EARTH','RETRYING')")
                    .param("now", Timestamp.from(now))
                    .param("tid", row.transferId())
                    .update();

            Counter.builder("bom.settlement.drained.total")
                    .tag("priority", String.valueOf(row.priority()))
                    .tag("direction", row.direction())
                    .register(meterRegistry)
                    .increment();
        }
        return rows;
    }

    public WireEnvelope buildSignedEnvelope(ClaimedSettlement row) {
        Instant now = clock.instant();
        EphemerisSnapshot eph = timeAndLink.ephemerisAt(now);
        WireMessageKind kind = "MARS_TO_EARTH".equals(row.direction())
                ? WireMessageKind.MARS_TO_EARTH_PAYMENT
                : WireMessageKind.EARTH_TO_MARS_PAYMENT;
        WireEnvelope unsigned = WireEnvelope.builder()
                .originPlanet(Planet.MARS)
                .messageSeq(row.messageSeq())
                .earthRef(row.earthRef())
                .kind(kind)
                .priority(row.priority())
                .departedAtUtc(now)
                .distanceKm(eph.distanceKm())
                .modelledOwltMs(eph.modelledOwltMs())
                .amountMinor(row.amountMinor())
                .currency(row.currency())
                .settlementCurrency(row.settlementCurrency() == null ? "USD" : row.settlementCurrency())
                .fxRate(row.fxRate() == null ? "1.00000000" : row.fxRate())
                .toEarthAccountRef(row.toEarthToken() == null ? "tok_mars_dest" : row.toEarthToken())
                .keyId(workerKeyId)
                .build();
        String sig = Ed25519Signer.signBase64(workerKeyPair.getPrivate(), unsigned.signingPayloadBytes());
        return unsigned.withSignature(sig);
    }

    @Transactional
    public void recordFailureOrDeadLetter(UUID settlementId, UUID transferId, int attempt, int maxAttempts, String error) {
        Instant now = clock.instant();
        if (attempt >= maxAttempts) {
            jdbc.sql("""
                            UPDATE earth_settlements
                            SET state = 'DEAD_LETTER', locked_by = NULL, locked_until = NULL,
                                last_error = :err, updated_at = :now
                            WHERE id = :id
                            """)
                    .param("err", error)
                    .param("now", Timestamp.from(now))
                    .param("id", settlementId)
                    .update();
            jdbc.sql("UPDATE transfers SET status = 'DEAD_LETTER', failure_code = :err, updated_at = :now WHERE id = :tid")
                    .param("err", error)
                    .param("now", Timestamp.from(now))
                    .param("tid", transferId)
                    .update();
            return;
        }
        long expSec = Math.min(3600L, 1L << Math.min(12, attempt));
        long jitterMs = Math.abs(random.nextLong()) % 500L;
        Instant nextRetry = now.plusSeconds(expSec).plusMillis(jitterMs);
        jdbc.sql("""
                        UPDATE earth_settlements
                        SET state = 'RETRYING', locked_by = NULL, locked_until = NULL,
                            next_retry_at = :nextRetry, last_error = :err, updated_at = :now
                        WHERE id = :id
                        """)
                .param("nextRetry", Timestamp.from(nextRetry))
                .param("err", error)
                .param("now", Timestamp.from(now))
                .param("id", settlementId)
                .update();
        jdbc.sql("UPDATE transfers SET status = 'RETRYING', updated_at = :now WHERE id = :tid")
                .param("now", Timestamp.from(now))
                .param("tid", transferId)
                .update();
    }

    public void recordLegEvent(UUID transferId, int attempt, String leg, long latencyMs, String linkStatus) {
        Instant now = clock.instant();
        EphemerisSnapshot eph = timeAndLink.ephemerisAt(now);
        long msd = timeAndLink.assignValueDate(now).msdValueDate();
        boolean isSpike = latencyMs > eph.modelledOwltMs() * 2L;
        jdbc.sql("""
                        INSERT INTO settlement_leg_events (
                            id, transfer_id, attempt_number, leg, latency_ms,
                            distance_km, modelled_light_time_ms, link_status, is_spike, msd_date, recorded_at
                        ) VALUES (
                            :id, :tid, :att, :leg, :lat, :dist, :owlt, :status, :spike, :msd, :now
                        )
                        ON CONFLICT (transfer_id, attempt_number, leg) DO NOTHING
                        """)
                .param("id", UUID.randomUUID())
                .param("tid", transferId)
                .param("att", Math.max(1, attempt))
                .param("leg", leg)
                .param("lat", Math.max(0L, latencyMs))
                .param("dist", eph.distanceKm())
                .param("owlt", eph.modelledOwltMs())
                .param("status", linkStatus)
                .param("spike", isSpike)
                .param("msd", msd)
                .param("now", Timestamp.from(now))
                .update();

        Timer.builder("bom.settlement.leg.duration")
                .tag("leg", leg)
                .tag("link_status", linkStatus)
                .register(meterRegistry)
                .record(Duration.ofMillis(Math.max(0L, latencyMs)));
    }

    /** Executes T+0 pre-drain sanctions check (ADR-010). */
    public boolean passesPreDrainSanctions(ClaimedSettlement row) {
        var res = sanctions.screenAndRecord(
                row.transferId(),
                row.initiatedBy(),
                row.toEarthToken() == null ? row.transferId().toString() : row.toEarthToken(),
                SanctionsScreeningService.Phase.T0_PRE_DRAIN_RESCREEN,
                clock.instant());
        return res == SanctionsScreeningService.Result.CLEAR;
    }

    private List<ClaimedSettlement> queryClaimable(Instant now, Integer priorityFilter, int maxItems) {
        String filter = priorityFilter == null ? "" : " AND es.priority = :priority ";
        String sql = """
                SELECT es.id, es.transfer_id, es.message_seq, es.direction, es.priority,
                       es.attempts, es.max_attempts, es.earth_ref,
                       t.amount_minor, t.currency, t.settlement_currency, t.fx_rate::text,
                       t.to_earth_account_token, t.initiated_by
                FROM earth_settlements es
                JOIN transfers t ON t.id = es.transfer_id
                WHERE es.state IN ('QUEUED_FOR_EARTH','RETRYING')
                  AND es.next_retry_at <= :now
                """ + filter + """
                ORDER BY es.priority ASC, es.next_retry_at ASC, es.message_seq ASC
                LIMIT :limit
                FOR UPDATE OF es SKIP LOCKED
                """;
        var spec = jdbc.sql(sql).param("now", Timestamp.from(now)).param("limit", maxItems);
        if (priorityFilter != null) {
            spec = spec.param("priority", priorityFilter);
        }
        return spec.query((rs, rowNum) -> new ClaimedSettlement(
                rs.getObject("id", UUID.class),
                rs.getObject("transfer_id", UUID.class),
                rs.getLong("message_seq"),
                rs.getString("direction"),
                rs.getInt("priority"),
                rs.getInt("attempts"),
                rs.getInt("max_attempts"),
                rs.getString("earth_ref"),
                rs.getLong("amount_minor"),
                rs.getString("currency"),
                rs.getString("settlement_currency"),
                rs.getString("fx_rate"),
                rs.getString("to_earth_account_token"),
                rs.getObject("initiated_by", UUID.class)))
                .list();
    }
}
