package com.bankofmars.analytics;

import static org.assertj.core.api.Assertions.assertThat;

import com.bankofmars.support.BaseIntegrationTest;
import com.bankofmars.time.repo.ConjunctionCalendarRepository;
import com.bankofmars.time.service.TimeAndLinkService;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Real PostgreSQL 16 integration tests for AnalyticsService SQL queries.
 */
class AnalyticsServiceIT extends BaseIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");

    @Test
    void overviewVolumeLatencyStatusesAndColoniesReturnAccurateMetrics() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        var timeSvc = new TimeAndLinkService(clock, new ConjunctionCalendarRepository(appJdbc()));
        var analytics = new AnalyticsService(appJdbc(), timeSvc, clock);

        var galeBefore = analytics.colonies().stream()
                .filter(c -> "GALE".equals(c.colonyCode()))
                .findFirst()
                .orElseThrow();

        UUID u1 = insertUser("an-1-" + UUID.randomUUID() + "@mars.local", "GALE");
        UUID a1 = insertAccount(u1, "MRS-GALE-A1-" + UUID.randomUUID().toString().substring(0, 6), 50_000L);
        UUID a2 = insertAccount(u1, "MRS-GALE-A2-" + UUID.randomUUID().toString().substring(0, 6), 25_000L);
        insertTransfer(u1, a1, a2, 1_000L, 50L, "SETTLED");
        insertTransfer(u1, a1, a2, 2_000L, 50L, "SETTLED");

        var overview = analytics.overview(30);
        assertThat(overview.totalTransfers()).isGreaterThanOrEqualTo(2);
        assertThat(overview.totalFeesMinor()).isGreaterThanOrEqualTo(100L);
        assertThat(overview.ledgerImbalanceMinor()).isZero();
        assertThat(overview.activeAccounts()).isGreaterThanOrEqualTo(2);

        var volume = analytics.volumeTimeseries(30);
        assertThat(volume).isNotEmpty();

        var latency = analytics.latency(30);
        assertThat(latency.days()).isEqualTo(30);
        assertThat(latency.overall().leg()).isEqualTo("ALL");

        var statuses = analytics.statuses();
        assertThat(statuses.statuses()).isNotEmpty();

        var colonies = analytics.colonies();
        assertThat(colonies).extracting(AnalyticsService.ColonyBreakdown::colonyCode)
                .contains("GALE", "HELLAS", "OLYMPUS");
        var gale = colonies.stream().filter(c -> "GALE".equals(c.colonyCode())).findFirst().orElseThrow();
        // Assert exact deltas against pre-test baseline (shared singleton Testcontainer DB)
        // to verify balance/volume are NOT multiplied by (accounts x transfers) Cartesian fanout.
        assertThat(gale.totalBalanceMinor() - galeBefore.totalBalanceMinor()).isEqualTo(75_000L);
        assertThat(gale.volumeMinor() - galeBefore.volumeMinor()).isEqualTo(3_000L);
        assertThat(gale.accountCount() - galeBefore.accountCount()).isEqualTo(2L);
        assertThat(gale.transferCount() - galeBefore.transferCount()).isEqualTo(2L);
    }

    private UUID insertUser(String email, String colony) {
        UUID id = UUID.randomUUID();
        ownerJdbc().sql("""
                        INSERT INTO users (id, email, password_hash, residence, colony_code, status, created_at, updated_at)
                        VALUES (:id, :email, '$argon2id$test', 'MARS', :colony, 'ACTIVE', :now, :now)
                        """)
                .param("id", id).param("email", email).param("colony", colony).param("now", Timestamp.from(NOW)).update();
        return id;
    }

    private UUID insertAccount(UUID userId, String acctNum, long bal) {
        UUID id = UUID.randomUUID();
        ownerJdbc().sql("""
                        INSERT INTO accounts (id, user_id, account_number, type, account_class, normal_side,
                                              currency, status, allow_negative, balance_minor, version, created_at, updated_at)
                        VALUES (:id, :uid, :num, 'CHECKING', 'LIABILITY', 'CREDIT',
                                'MRS', 'ACTIVE', FALSE, :bal, 0, :now, :now)
                        """)
                .param("id", id).param("uid", userId).param("num", acctNum)
                .param("bal", bal).param("now", Timestamp.from(NOW)).update();
        return id;
    }

    private void insertTransfer(UUID userId, UUID from, UUID to, long amt, long fee, String status) {
        UUID id = UUID.randomUUID();
        ownerJdbc().sql("""
                        INSERT INTO transfers (
                            id, initiated_by, direction, kind, status, from_account_id, to_account_id,
                            amount_minor, fee_minor, currency, value_date, msd_value_date,
                            cutoff_rule_version, idempotency_key, created_at, updated_at
                        ) VALUES (
                            :id, :uid, 'MARS_TO_MARS', 'INTERNAL', :status, :fromId, :toId,
                            :amt, :fee, 'MRS', :vd, 54384, 'MTC_1800_V1', :idem, :now, :now
                        )
                        """)
                .param("id", id).param("uid", userId).param("status", status)
                .param("fromId", from).param("toId", to).param("amt", amt).param("fee", fee)
                .param("vd", Date.valueOf(LocalDate.of(2026, 12, 26)))
                .param("idem", "an-" + id).param("now", Timestamp.from(NOW)).update();
    }
}
