package com.bankofmars.analytics;

import com.bankofmars.time.service.TimeAndLinkService;
import com.bankofmars.time.service.TimeAndLinkService.LinkStateSnapshot;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Exports low-cardinality Prometheus business & settlement gauges aligned with
 * the Bank of Mars Grafana dashboards and alerts (ADR-011).
 */
@Component
public class AnalyticsMetricsBinder {

    private static final Logger LOG = LoggerFactory.getLogger(AnalyticsMetricsBinder.class);
    private static final List<String> QUEUE_STATES = List.of("QUEUED_FOR_EARTH", "RETRYING", "IN_TRANSIT", "DEAD_LETTER");

    private final JdbcClient jdbc;
    private final TimeAndLinkService timeAndLink;
    private final Clock clock;

    private final Map<String, AtomicLong> queueDepthByState = new ConcurrentHashMap<>();
    private final AtomicLong suspenseMrs = new AtomicLong(0);
    private final AtomicLong openBreaks = new AtomicLong(0);
    private final AtomicInteger linkUp = new AtomicInteger(1);
    private final AtomicInteger owltSeconds = new AtomicInteger(0);
    private final AtomicLong pendingApprovals = new AtomicLong(0);
    private final AtomicLong unpublishedOutbox = new AtomicLong(0);
    private final AtomicLong ledgerImbalance = new AtomicLong(0);
    private final AtomicLong activeAccountsMrs = new AtomicLong(0);

    public AnalyticsMetricsBinder(
            MeterRegistry registry,
            JdbcClient jdbc,
            TimeAndLinkService timeAndLink,
            Clock clock) {
        this.jdbc = jdbc;
        this.timeAndLink = timeAndLink;
        this.clock = clock;

        for (String state : QUEUE_STATES) {
            AtomicLong holder = queueDepthByState.computeIfAbsent(state, k -> new AtomicLong(0));
            Gauge.builder("bom.settlement.queue.depth", holder, AtomicLong::get)
                    .tag("state", state)
                    .register(registry);
        }
        Gauge.builder("bom.reconciliation.unreconciled.suspense.minor", suspenseMrs, AtomicLong::get)
                .tag("currency", "MRS")
                .register(registry);
        Gauge.builder("bom.reconciliation.open.breaks", openBreaks, AtomicLong::get)
                .tag("taxonomy", "ALL")
                .register(registry);
        Gauge.builder("bom.earth.link.up", linkUp, AtomicInteger::get)
                .register(registry);
        Gauge.builder("bom.earth.link.owlt.seconds", owltSeconds, AtomicInteger::get)
                .register(registry);
        Gauge.builder("bom.transfers.pending.approvals", pendingApprovals, AtomicLong::get)
                .register(registry);
        Gauge.builder("bom.outbox.unpublished.total", unpublishedOutbox, AtomicLong::get)
                .register(registry);
        Gauge.builder("bom.ledger.imbalance.minor", ledgerImbalance, AtomicLong::get)
                .register(registry);
        Gauge.builder("bom.active.accounts.total", activeAccountsMrs, AtomicLong::get)
                .tag("type", "CUSTOMER")
                .tag("currency", "MRS")
                .register(registry);
    }

    @Scheduled(fixedDelayString = "${bom.analytics.metrics-refresh-ms:15000}", initialDelay = 5000)
    public void refresh() {
        try {
            LinkStateSnapshot link = timeAndLink.linkStateAt(clock.instant());
            linkUp.set("UP".equals(link.status()) ? 1 : 0);
            owltSeconds.set(link.oneWayLightTimeSeconds());

            Map<String, Long> counts = new ConcurrentHashMap<>();
            jdbc.sql("SELECT state, count(*) AS cnt FROM earth_settlements GROUP BY state")
                    .query((rs, rowNum) -> {
                        counts.put(rs.getString("state"), rs.getLong("cnt"));
                        return null;
                    })
                    .list();
            for (String state : QUEUE_STATES) {
                queueDepthByState.get(state).set(counts.getOrDefault(state, 0L));
            }

            suspenseMrs.set(queryLong("SELECT COALESCE(SUM(balance_minor), 0) FROM accounts WHERE type = 'SUSPENSE' AND currency = 'MRS'"));
            openBreaks.set(queryLong("SELECT count(*) FROM reconciliation_breaks WHERE status IN ('OPEN','ASSIGNED')"));
            pendingApprovals.set(queryLong("SELECT count(*) FROM maker_checker_approvals WHERE status = 'PENDING'"));
            unpublishedOutbox.set(queryLong("SELECT count(*) FROM outbox_events WHERE published_at IS NULL"));
            activeAccountsMrs.set(queryLong("SELECT count(*) FROM accounts WHERE status = 'ACTIVE' AND user_id IS NOT NULL AND currency = 'MRS'"));
            ledgerImbalance.set(queryLong("""
                    SELECT COALESCE(SUM(ABS(net)), 0) FROM (
                        SELECT currency, SUM(CASE WHEN side = 'CREDIT' THEN amount_minor ELSE -amount_minor END) AS net
                        FROM ledger_entries
                        GROUP BY currency
                    ) t
                    """));
        } catch (Exception ex) {
            LOG.debug("Skipping analytics metrics refresh: {}", ex.getMessage());
        }
    }

    private long queryLong(String sql) {
        Long val = jdbc.sql(sql).query(Long.class).single();
        return val == null ? 0L : val;
    }
}
