package com.bankofmars.analytics;

import com.bankofmars.time.service.TimeAndLinkService;
import com.bankofmars.time.service.TimeAndLinkService.LinkStateSnapshot;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * SQL-backed operational & executive analytics service for {@code /api/v1/analytics/**}.
 */
@Service
public class AnalyticsService {

    public record OverviewKpis(
            String window,
            Instant asOfUtc,
            long totalTransfers,
            long settledTransfers,
            long queuedTransfers,
            long inTransitTransfers,
            long dlqCount,
            long failedCount,
            long totalVolumeMinor,
            long totalFeesMinor,
            long activeAccounts,
            long totalCustomers,
            double slaAttainmentPct,
            int currentLightTimeSeconds,
            String linkStatus,
            long openReconBreaks,
            long pendingApprovals,
            long unreconciledSuspenseMinor,
            long ledgerImbalanceMinor,
            Double settlementP50Ms,
            Double settlementP95Ms,
            Double settlementP99Ms
    ) {}

    public record VolumePoint(
            String date,
            String currency,
            String direction,
            long count,
            long volumeMinor,
            long feeMinor
    ) {}

    public record LatencyStats(
            String leg,
            long sampleCount,
            long spikeCount,
            Double avgMs,
            Double p50Ms,
            Double p95Ms,
            Double p99Ms
    ) {}

    public record LatencySeriesPoint(
            String date,
            String leg,
            long sampleCount,
            Double p50Ms,
            Double p95Ms,
            Double avgLightTimeMs
    ) {}

    public record LatencyResponse(
            int days,
            LatencyStats overall,
            List<LatencyStats> byLeg,
            List<LatencySeriesPoint> timeseries
    ) {}

    public record ColonyBreakdown(
            String colonyCode,
            String colonyName,
            long customerCount,
            long accountCount,
            long totalBalanceMinor,
            long transferCount,
            long volumeMinor
    ) {}

    public record StatusBreakdown(
            String status,
            String direction,
            long count,
            long volumeMinor
    ) {}

    public record ErrorDistributionItem(
            String failureCode,
            long count
    ) {}

    public record StatusesResponse(
            List<StatusBreakdown> statuses,
            List<ErrorDistributionItem> errorDistribution
    ) {}

    private final JdbcClient jdbc;
    private final TimeAndLinkService timeAndLink;
    private final Clock clock;

    public AnalyticsService(JdbcClient jdbc, TimeAndLinkService timeAndLink, Clock clock) {
        this.jdbc = jdbc;
        this.timeAndLink = timeAndLink;
        this.clock = clock;
    }

    public OverviewKpis overview(int windowDays) {
        int days = clampDays(windowDays);
        Instant now = clock.instant();
        Instant since = now.minus(Duration.ofDays(days));
        Timestamp sinceTs = Timestamp.from(since);
        LinkStateSnapshot link = timeAndLink.linkStateAt(now);

        long totalTransfers = queryLong("SELECT count(*) FROM transfers WHERE created_at >= :since", sinceTs);
        long settledTransfers = queryLong("SELECT count(*) FROM transfers WHERE status = 'SETTLED' AND created_at >= :since", sinceTs);
        long queuedTransfers = queryLong("SELECT count(*) FROM earth_settlements WHERE state IN ('QUEUED_FOR_EARTH','RETRYING')");
        long inTransitTransfers = queryLong("SELECT count(*) FROM earth_settlements WHERE state = 'IN_TRANSIT'");
        long dlqCount = queryLong("SELECT count(*) FROM earth_settlements WHERE state = 'DEAD_LETTER'");
        long failedCount = queryLong("SELECT count(*) FROM transfers WHERE status IN ('FAILED','DEAD_LETTER') AND created_at >= :since", sinceTs);
        long totalVolumeMinor = queryLong("SELECT COALESCE(SUM(amount_minor), 0) FROM transfers WHERE created_at >= :since", sinceTs);
        long totalFeesMinor = queryLong("SELECT COALESCE(SUM(fee_minor), 0) FROM transfers WHERE created_at >= :since", sinceTs);
        long activeAccounts = queryLong("SELECT count(*) FROM accounts WHERE status = 'ACTIVE' AND user_id IS NOT NULL");
        long totalCustomers = queryLong("SELECT count(*) FROM users WHERE status = 'ACTIVE'");
        long openReconBreaks = queryLong("SELECT count(*) FROM reconciliation_breaks WHERE status IN ('OPEN','ASSIGNED')");
        long pendingApprovals = queryLong("SELECT count(*) FROM maker_checker_approvals WHERE status = 'PENDING'");
        long suspense = queryLong("SELECT COALESCE(SUM(balance_minor), 0) FROM accounts WHERE type = 'SUSPENSE'");
        long ledgerImbalance = queryLong("""
                SELECT COALESCE(SUM(ABS(net)), 0) FROM (
                    SELECT currency, SUM(CASE WHEN side = 'CREDIT' THEN amount_minor ELSE -amount_minor END) AS net
                    FROM ledger_entries
                    GROUP BY currency
                ) t
                """);

        LatencyStats overallLatency = overallLatency(sinceTs);
        double slaPct;
        if (overallLatency.sampleCount() > 0) {
            slaPct = round2(100.0 * (overallLatency.sampleCount() - overallLatency.spikeCount()) / overallLatency.sampleCount());
        } else if (totalTransfers > 0) {
            long nonFailed = Math.max(0L, totalTransfers - failedCount - dlqCount);
            slaPct = round2(100.0 * nonFailed / totalTransfers);
        } else {
            slaPct = 100.0;
        }

        return new OverviewKpis(
                days + "d",
                now,
                totalTransfers,
                settledTransfers,
                queuedTransfers,
                inTransitTransfers,
                dlqCount,
                failedCount,
                totalVolumeMinor,
                totalFeesMinor,
                activeAccounts,
                totalCustomers,
                slaPct,
                link.oneWayLightTimeSeconds(),
                link.status(),
                openReconBreaks,
                pendingApprovals,
                suspense,
                ledgerImbalance,
                overallLatency.p50Ms(),
                overallLatency.p95Ms(),
                overallLatency.p99Ms());
    }

    public List<VolumePoint> volumeTimeseries(int windowDays) {
        int days = clampDays(windowDays);
        Timestamp sinceTs = Timestamp.from(clock.instant().minus(Duration.ofDays(days)));
        return jdbc.sql("""
                        SELECT to_char(date_trunc('day', created_at AT TIME ZONE 'UTC'), 'YYYY-MM-DD') AS day,
                               currency,
                               direction,
                               count(*) AS cnt,
                               COALESCE(SUM(amount_minor), 0) AS vol,
                               COALESCE(SUM(fee_minor), 0) AS fees
                        FROM transfers
                        WHERE created_at >= :since
                        GROUP BY day, currency, direction
                        ORDER BY day ASC, direction ASC, currency ASC
                        """)
                .param("since", sinceTs)
                .query((rs, rowNum) -> new VolumePoint(
                        rs.getString("day"),
                        rs.getString("currency"),
                        rs.getString("direction"),
                        rs.getLong("cnt"),
                        rs.getLong("vol"),
                        rs.getLong("fees")))
                .list();
    }

    public LatencyResponse latency(int windowDays) {
        int days = clampDays(windowDays);
        Timestamp sinceTs = Timestamp.from(clock.instant().minus(Duration.ofDays(days)));
        LatencyStats overall = overallLatency(sinceTs);

        List<LatencyStats> byLeg = jdbc.sql("""
                        SELECT leg,
                               count(*) AS cnt,
                               count(*) FILTER (WHERE is_spike) AS spikes,
                               AVG(latency_ms)::double precision AS avg_ms,
                               percentile_cont(0.50) WITHIN GROUP (ORDER BY latency_ms) AS p50_ms,
                               percentile_cont(0.95) WITHIN GROUP (ORDER BY latency_ms) AS p95_ms,
                               percentile_cont(0.99) WITHIN GROUP (ORDER BY latency_ms) AS p99_ms
                        FROM settlement_leg_events
                        WHERE recorded_at >= :since
                        GROUP BY leg
                        ORDER BY leg ASC
                        """)
                .param("since", sinceTs)
                .query((rs, rowNum) -> mapLatencyStats(rs.getString("leg"), rs))
                .list();

        List<LatencySeriesPoint> series = jdbc.sql("""
                        SELECT to_char(date_trunc('day', recorded_at AT TIME ZONE 'UTC'), 'YYYY-MM-DD') AS day,
                               leg,
                               count(*) AS cnt,
                               percentile_cont(0.50) WITHIN GROUP (ORDER BY latency_ms) AS p50_ms,
                               percentile_cont(0.95) WITHIN GROUP (ORDER BY latency_ms) AS p95_ms,
                               AVG(modelled_light_time_ms)::double precision AS avg_owlt_ms
                        FROM settlement_leg_events
                        WHERE recorded_at >= :since
                        GROUP BY day, leg
                        ORDER BY day ASC, leg ASC
                        """)
                .param("since", sinceTs)
                .query((rs, rowNum) -> new LatencySeriesPoint(
                        rs.getString("day"),
                        rs.getString("leg"),
                        rs.getLong("cnt"),
                        roundNullable(rs.getObject("p50_ms", Double.class)),
                        roundNullable(rs.getObject("p95_ms", Double.class)),
                        roundNullable(rs.getObject("avg_owlt_ms", Double.class))))
                .list();

        return new LatencyResponse(days, overall, byLeg, series);
    }

    public List<ColonyBreakdown> colonies() {
        return jdbc.sql("""
                        SELECT c.code AS colony_code,
                               c.name AS colony_name,
                               COUNT(DISTINCT u.id) AS customer_count,
                               COUNT(DISTINCT a.id) AS account_count,
                               COALESCE(DISTINCT_ACCT.bal, 0) AS total_balance,
                               COUNT(DISTINCT t.id) AS transfer_count,
                               COALESCE(DISTINCT_TX.amt, 0) AS volume_minor
                        FROM colonies c
                        LEFT JOIN users u ON u.colony_code = c.code AND u.status = 'ACTIVE'
                        LEFT JOIN accounts a ON a.user_id = u.id AND a.status = 'ACTIVE'
                        LEFT JOIN LATERAL (
                            SELECT COALESCE(SUM(a2.balance_minor), 0) AS bal
                            FROM accounts a2
                            JOIN users u2 ON u2.id = a2.user_id
                            WHERE u2.colony_code = c.code AND a2.status = 'ACTIVE'
                        ) DISTINCT_ACCT ON TRUE
                        LEFT JOIN transfers t ON t.initiated_by = u.id
                        LEFT JOIN LATERAL (
                            SELECT COALESCE(SUM(t2.amount_minor), 0) AS amt
                            FROM transfers t2
                            JOIN users u3 ON u3.id = t2.initiated_by
                            WHERE u3.colony_code = c.code
                        ) DISTINCT_TX ON TRUE
                        GROUP BY c.code, c.name, DISTINCT_ACCT.bal, DISTINCT_TX.amt
                        ORDER BY c.code ASC
                        """)
                .query((rs, rowNum) -> new ColonyBreakdown(
                        rs.getString("colony_code"),
                        rs.getString("colony_name"),
                        rs.getLong("customer_count"),
                        rs.getLong("account_count"),
                        rs.getLong("total_balance"),
                        rs.getLong("transfer_count"),
                        rs.getLong("volume_minor")))
                .list();
    }

    public StatusesResponse statuses() {
        List<StatusBreakdown> statuses = jdbc.sql("""
                        SELECT status, direction, count(*) AS cnt, COALESCE(SUM(amount_minor), 0) AS vol
                        FROM transfers
                        GROUP BY status, direction
                        ORDER BY cnt DESC, status ASC
                        """)
                .query((rs, rowNum) -> new StatusBreakdown(
                        rs.getString("status"),
                        rs.getString("direction"),
                        rs.getLong("cnt"),
                        rs.getLong("vol")))
                .list();

        List<ErrorDistributionItem> errors = jdbc.sql("""
                        SELECT code, SUM(cnt) AS total FROM (
                            SELECT COALESCE(failure_code, 'UNKNOWN') AS code, count(*) AS cnt
                            FROM transfers
                            WHERE failure_code IS NOT NULL
                            GROUP BY failure_code
                            UNION ALL
                            SELECT COALESCE(last_error, 'UNKNOWN') AS code, count(*) AS cnt
                            FROM earth_settlements
                            WHERE last_error IS NOT NULL AND state IN ('RETRYING','DEAD_LETTER','FAILED')
                            GROUP BY last_error
                        ) e
                        GROUP BY code
                        ORDER BY total DESC
                        LIMIT 20
                        """)
                .query((rs, rowNum) -> new ErrorDistributionItem(
                        rs.getString("code"),
                        rs.getLong("total")))
                .list();

        return new StatusesResponse(statuses, errors);
    }

    private LatencyStats overallLatency(Timestamp sinceTs) {
        return jdbc.sql("""
                        SELECT count(*) AS cnt,
                               count(*) FILTER (WHERE is_spike) AS spikes,
                               AVG(latency_ms)::double precision AS avg_ms,
                               percentile_cont(0.50) WITHIN GROUP (ORDER BY latency_ms) AS p50_ms,
                               percentile_cont(0.95) WITHIN GROUP (ORDER BY latency_ms) AS p95_ms,
                               percentile_cont(0.99) WITHIN GROUP (ORDER BY latency_ms) AS p99_ms
                        FROM settlement_leg_events
                        WHERE recorded_at >= :since
                        """)
                .param("since", sinceTs)
                .query((rs, rowNum) -> mapLatencyStats("ALL", rs))
                .single();
    }

    private static LatencyStats mapLatencyStats(String leg, ResultSet rs) throws SQLException {
        return new LatencyStats(
                leg,
                rs.getLong("cnt"),
                rs.getLong("spikes"),
                roundNullable(rs.getObject("avg_ms", Double.class)),
                roundNullable(rs.getObject("p50_ms", Double.class)),
                roundNullable(rs.getObject("p95_ms", Double.class)),
                roundNullable(rs.getObject("p99_ms", Double.class)));
    }

    private long queryLong(String sql) {
        Long val = jdbc.sql(sql).query(Long.class).single();
        return val == null ? 0L : val;
    }

    private long queryLong(String sql, Timestamp sinceTs) {
        Long val = jdbc.sql(sql).param("since", sinceTs).query(Long.class).single();
        return val == null ? 0L : val;
    }

    private static int clampDays(int days) {
        return Math.max(1, Math.min(365, days));
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static Double roundNullable(Double v) {
        return v == null ? null : round2(v);
    }
}
