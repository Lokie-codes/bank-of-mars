package com.bankofmars.transfer.internal;

import com.bankofmars.auth.security.AuthPrincipal;
import com.bankofmars.shared.crypto.HashUtils;
import com.bankofmars.shared.domain.Money;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import com.bankofmars.time.math.EphemerisSnapshot;
import com.bankofmars.time.service.TimeAndLinkService;
import com.bankofmars.transfer.internal.TransferService.JourneyEventDto;
import com.bankofmars.transfer.internal.TransferService.StructuredEtaDto;
import com.bankofmars.transfer.internal.TransferService.TransferDto;
import com.bankofmars.transfer.internal.TransferService.TransferJourneyDto;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Read-only query, visibility/BOLA enforcement, keyset listing, causal journey timeline,
 * and sanitized capability-token tracking service for transfers.
 */
@Service
public class TransferReadService {

    private static final String SELECT_TRANSFER_COLUMNS = """
            SELECT id, direction, status, from_account_id, to_account_id, to_earth_masked,
                   amount_minor, fee_minor, currency, settlement_amount_minor, settlement_currency,
                   fx_rate, value_date, msd_value_date, cancel_window_until,
                   eta_earth_at, eta_mars_msd, failure_code, created_at, settled_at
            FROM transfers
            """;

    private record SettlementSnapshot(
            String state,
            Timestamp departedAt,
            Timestamp earthReceivedAt,
            Timestamp settledAt,
            long messageSeq,
            int priority
    ) {}

    private final JdbcClient jdbc;
    private final TimeAndLinkService timeAndLink;

    public TransferReadService(JdbcClient jdbc, TimeAndLinkService timeAndLink) {
        this.jdbc = jdbc;
        this.timeAndLink = timeAndLink;
    }

    public Optional<TransferDto> findById(UUID transferId) {
        return jdbc.sql(SELECT_TRANSFER_COLUMNS + " WHERE id = :id")
                .param("id", transferId)
                .query(TransferReadService::mapTransfer)
                .optional();
    }

    public void requireReadable(AuthPrincipal principal, UUID transferId) {
        UUID owner = jdbc.sql("SELECT initiated_by FROM transfers WHERE id = :id")
                .param("id", transferId)
                .query(UUID.class)
                .optional()
                .orElseThrow(() -> DomainException.notFound("Transfer not found"));
        if (!principal.isStaff() && !owner.equals(principal.userId())) {
            throw new DomainException(ErrorCode.FORBIDDEN, "You do not have access to this transfer");
        }
    }

    public Optional<TransferDto> findVisibleById(AuthPrincipal principal, UUID transferId) {
        requireReadable(principal, transferId);
        return findById(transferId);
    }

    public List<TransferDto> listVisible(
            UUID userId,
            boolean isStaff,
            String direction,
            String status,
            String search,
            Instant beforeCreatedAt,
            UUID beforeId,
            int limit) {
        StringBuilder sql = new StringBuilder(SELECT_TRANSFER_COLUMNS).append(" WHERE 1=1");
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("limit", limit);

        if (!isStaff) {
            sql.append(" AND initiated_by = :uid");
            params.put("uid", userId);
        }
        if (hasText(direction)) {
            sql.append(" AND direction = :dir");
            params.put("dir", direction);
        }
        if (hasText(status)) {
            sql.append(" AND status = :status");
            params.put("status", status);
        }
        if (hasText(search)) {
            sql.append(" AND (id::text ILIKE :search OR COALESCE(to_earth_masked,'') ILIKE :search OR COALESCE(failure_code,'') ILIKE :search)");
            params.put("search", "%" + search.trim() + "%");
        }
        if (beforeCreatedAt != null && beforeId != null) {
            sql.append(" AND (created_at, id) < (:beforeTs, :beforeId)");
            params.put("beforeTs", Timestamp.from(beforeCreatedAt));
            params.put("beforeId", beforeId);
        }
        sql.append(" ORDER BY created_at DESC, id DESC LIMIT :limit");

        var spec = jdbc.sql(sql.toString());
        for (var entry : params.entrySet()) {
            spec = spec.param(entry.getKey(), entry.getValue());
        }
        return spec.query(TransferReadService::mapTransfer).list();
    }

    public TransferJourneyDto getJourneyById(UUID transferId, boolean sanitized) {
        TransferDto t = findById(transferId).orElseThrow(() -> DomainException.notFound("Transfer not found"));
        EphemerisSnapshot eph = timeAndLink.ephemerisAt(t.createdAt());
        boolean isInternal = "MARS_TO_MARS".equals(t.direction());
        String originPlanet = "EARTH_TO_MARS".equals(t.direction()) ? "EARTH" : "MARS";

        String prevTid = MDC.get("transferId");
        MDC.put("transferId", transferId.toString());
        try {
            List<JourneyEventDto> events = new ArrayList<>();
            events.add(new JourneyEventDto(
                    "INITIATED", t.createdAt(), t.msdValueDate(), originPlanet,
                    sanitized ? "Transfer accepted" : "Transfer recorded on " + originPlanet + " ledger"));

            Integer queuePos = null;
            if (!isInternal) {
                events.addAll(loadLegEvents(transferId, sanitized));
                queuePos = appendSettlementEventsAndComputeQueuePos(transferId, t.msdValueDate(), originPlanet, events);
            }

            if (t.settledAt() != null) {
                events.add(new JourneyEventDto("SETTLED", t.settledAt(), t.msdValueDate(),
                        "MARS_TO_EARTH".equals(t.direction()) ? "EARTH" : "MARS",
                        "Finality reached and clearing closed"));
            } else if (!"INITIATED".equals(t.status())) {
                events.add(new JourneyEventDto(t.status(), t.createdAt(), t.msdValueDate(), originPlanet,
                        "Current causally verified state: " + t.status()));
            }

            return new TransferJourneyDto(
                    sanitized ? null : t.id(),
                    t.direction(),
                    t.status(),
                    queuePos,
                    isInternal ? 0 : eph.oneWayLightTimeSeconds(),
                    isInternal ? null : eph.distanceKm(),
                    t.eta(),
                    events);
        } finally {
            if (prevTid == null) {
                MDC.remove("transferId");
            } else {
                MDC.put("transferId", prevTid);
            }
        }
    }

    public TransferJourneyDto trackByShareToken(String rawToken) {
        String hash = HashUtils.sha256Hex(rawToken);
        UUID transferId = jdbc.sql("SELECT id FROM transfers WHERE share_token_hash = :hash")
                .param("hash", hash)
                .query(UUID.class)
                .optional()
                .orElseThrow(() -> DomainException.notFound("Tracking link not found"));
        return getJourneyById(transferId, true);
    }

    private List<JourneyEventDto> loadLegEvents(UUID transferId, boolean sanitized) {
        return jdbc.sql("""
                        SELECT leg, latency_ms, link_status, msd_date, recorded_at
                        FROM settlement_leg_events
                        WHERE transfer_id = :tid
                        ORDER BY recorded_at ASC
                        """)
                .param("tid", transferId)
                .query((rs, rowNum) -> {
                    String leg = rs.getString("leg");
                    String state = "MARS_TO_EARTH_LEG".equals(leg) ? "IN_TRANSIT" : leg;
                    String planet = "MARS_TO_EARTH_LEG".equals(leg) ? "EARTH" : "MARS";
                    String note = sanitized
                            ? "Interplanetary leg observed (" + rs.getString("link_status") + ")"
                            : leg + " completed in " + rs.getLong("latency_ms") + "ms (" + rs.getString("link_status") + ")";
                    return new JourneyEventDto(
                            state,
                            rs.getTimestamp("recorded_at").toInstant(),
                            rs.getLong("msd_date"),
                            planet,
                            note);
                })
                .list();
    }

    private Integer appendSettlementEventsAndComputeQueuePos(
            UUID transferId, long msdValueDate, String originPlanet, List<JourneyEventDto> events) {
        Optional<SettlementSnapshot> settlementOpt = jdbc.sql("""
                        SELECT state, departed_at, earth_received_at, settled_at, message_seq, priority
                        FROM earth_settlements
                        WHERE transfer_id = :tid
                        """)
                .param("tid", transferId)
                .query((rs, rowNum) -> new SettlementSnapshot(
                        rs.getString("state"),
                        rs.getTimestamp("departed_at"),
                        rs.getTimestamp("earth_received_at"),
                        rs.getTimestamp("settled_at"),
                        rs.getLong("message_seq"),
                        rs.getInt("priority")))
                .optional();

        if (settlementOpt.isEmpty()) {
            return null;
        }
        SettlementSnapshot s = settlementOpt.get();
        Integer queuePos = null;
        if ("QUEUED_FOR_EARTH".equals(s.state()) || "RETRYING".equals(s.state())) {
            Long ahead = jdbc.sql("""
                            SELECT count(*) FROM earth_settlements
                            WHERE state IN ('QUEUED_FOR_EARTH','RETRYING')
                              AND (priority < :p OR (priority = :p AND message_seq < :seq))
                            """)
                    .param("p", s.priority())
                    .param("seq", s.messageSeq())
                    .query(Long.class)
                    .single();
            queuePos = ahead == null ? 1 : ahead.intValue() + 1;
        }
        if (s.departedAt() != null) {
            events.add(new JourneyEventDto("DISPATCHED", s.departedAt().toInstant(), msdValueDate, originPlanet,
                    "Dispatched onto interplanetary wire"));
        }
        if (s.earthReceivedAt() != null) {
            events.add(new JourneyEventDto("EARTH_RECEIVED", s.earthReceivedAt().toInstant(), msdValueDate, "EARTH",
                    "Verified acknowledgement received from Earth"));
        }
        return queuePos;
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    private static TransferDto mapTransfer(ResultSet rs, int rowNum) throws SQLException {
        Timestamp cancelTs = rs.getTimestamp("cancel_window_until");
        Timestamp etaTs = rs.getTimestamp("eta_earth_at");
        Timestamp settledTs = rs.getTimestamp("settled_at");
        Double etaMsd = rs.getObject("eta_mars_msd") == null ? null : rs.getDouble("eta_mars_msd");
        StructuredEtaDto eta = etaTs == null ? null
                : new StructuredEtaDto(etaTs.toInstant().toString(), etaMsd == null ? 0.0 : etaMsd, null, "HIGH");
        var fx = rs.getBigDecimal("fx_rate");
        return new TransferDto(
                rs.getObject("id", UUID.class),
                rs.getString("direction"),
                rs.getString("status"),
                rs.getObject("from_account_id", UUID.class),
                rs.getObject("to_account_id", UUID.class),
                rs.getString("to_earth_masked"),
                rs.getLong("amount_minor"),
                rs.getLong("fee_minor"),
                rs.getString("currency"),
                (Long) rs.getObject("settlement_amount_minor"),
                rs.getString("settlement_currency"),
                fx == null ? null : Money.formatFxRate(fx),
                rs.getDate("value_date").toLocalDate().toString(),
                rs.getLong("msd_value_date"),
                cancelTs == null ? null : cancelTs.toInstant(),
                eta,
                rs.getString("failure_code"),
                rs.getTimestamp("created_at").toInstant(),
                settledTs == null ? null : settledTs.toInstant());
    }
}
