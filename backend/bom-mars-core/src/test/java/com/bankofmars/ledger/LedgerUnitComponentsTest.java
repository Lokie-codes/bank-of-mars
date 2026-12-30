package com.bankofmars.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.bankofmars.audit.AuditLogService;
import com.bankofmars.config.BomProperties;
import com.bankofmars.ledger.idempotency.IdempotencyService;
import com.bankofmars.ledger.posting.JournalPoster;
import com.bankofmars.ledger.posting.JournalPoster.JournalLeg;
import com.bankofmars.shared.domain.Currency;
import com.bankofmars.shared.domain.LedgerSide;
import com.bankofmars.shared.domain.NormalSide;
import com.bankofmars.shared.domain.ValueDate;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Fast unit tests for JournalPoster validation, Idempotency hashing, and AuditLog PII guardrails.
 */
class LedgerUnitComponentsTest {

    private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");

    @Test
    void journalLegRejectsNullAndNonPositiveAmounts() {
        UUID a = UUID.randomUUID();
        assertThatThrownBy(() -> new JournalLeg(null, LedgerSide.DEBIT, 100, Currency.MRS))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JournalLeg(a, null, 100, Currency.MRS))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JournalLeg(a, LedgerSide.DEBIT, 100, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JournalLeg(a, LedgerSide.DEBIT, 0, Currency.MRS))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JournalLeg(a, LedgerSide.CREDIT, -50, Currency.MRS))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void normalSideDeltaFollowsDoubleEntryAccountingSigns() {
        assertThat(JournalPoster.computeNormalSideDelta(NormalSide.DEBIT, LedgerSide.DEBIT, 500)).isEqualTo(500);
        assertThat(JournalPoster.computeNormalSideDelta(NormalSide.DEBIT, LedgerSide.CREDIT, 500)).isEqualTo(-500);
        assertThat(JournalPoster.computeNormalSideDelta(NormalSide.CREDIT, LedgerSide.CREDIT, 500)).isEqualTo(500);
        assertThat(JournalPoster.computeNormalSideDelta(NormalSide.CREDIT, LedgerSide.DEBIT, 500)).isEqualTo(-500);
    }

    @Test
    void postJournalRejectsSingleLegAndUnbalancedJournalsBeforeTouchingDb() {
        JournalPoster poster = new JournalPoster(mock(JdbcClient.class), mock(JdbcTemplate.class));
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        ValueDate vd = new ValueDate(LocalDate.of(2026, 12, 26), 54384L, "MTC_1800_V1");

        assertThatThrownBy(() -> poster.postJournal(UUID.randomUUID(), null, "TRANSFER", UUID.randomUUID(), vd, NOW,
                List.of(new JournalLeg(a, LedgerSide.DEBIT, 100, Currency.MRS))))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> poster.postJournal(UUID.randomUUID(), null, "TRANSFER", UUID.randomUUID(), vd, NOW,
                List.of(
                        new JournalLeg(a, LedgerSide.DEBIT, 100, Currency.MRS),
                        new JournalLeg(b, LedgerSide.CREDIT, 99, Currency.MRS))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unbalanced");

        // Multi-currency where each currency only has 1 leg
        assertThatThrownBy(() -> poster.postJournal(UUID.randomUUID(), null, "FX", UUID.randomUUID(), vd, NOW,
                List.of(
                        new JournalLeg(a, LedgerSide.DEBIT, 100, Currency.USD),
                        new JournalLeg(b, LedgerSide.CREDIT, 100, Currency.MRS))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least 2 legs");
    }

    @Test
    void idempotencyRequestHashIsDeterministicAndSensitiveToMethodPathAndBody() {
        BomProperties props = new BomProperties(
                new BomProperties.LedgerProperties(1, 1_000_000_000L, 50L, 150L, 150L),
                new BomProperties.DbProperties("3s", "5s"),
                new BomProperties.SettlementProperties(50, 100, 10, 60, List.of(4, 3, 2, 1), "http://localhost:8081", false),
                new BomProperties.AuthProperties("https://test", 900, 30, 5, 15, true, 60, 120),
                new BomProperties.IdempotencyProperties(30, 30),
                new BomProperties.PrngProperties(42L),
                new BomProperties.TracingProperties(1.0));
        IdempotencyService svc = new IdempotencyService(mock(JdbcClient.class), props, Clock.fixed(NOW, ZoneOffset.UTC));

        String h1 = svc.computeRequestHash("POST", "/api/v1/transfers", "{\"amount\":100}");
        String h2 = svc.computeRequestHash("POST", "/api/v1/transfers", "{\"amount\":100}");
        String hDiffBody = svc.computeRequestHash("POST", "/api/v1/transfers", "{\"amount\":101}");
        String hDiffPath = svc.computeRequestHash("POST", "/api/v1/transfers/earth", "{\"amount\":100}");
        String hDiffMethod = svc.computeRequestHash("PUT", "/api/v1/transfers", "{\"amount\":100}");
        String hNullBody = svc.computeRequestHash("POST", "/api/v1/transfers", null);

        assertThat(h1).isEqualTo(h2).hasSize(64);
        assertThat(h1).isNotEqualTo(hDiffBody).isNotEqualTo(hDiffPath).isNotEqualTo(hDiffMethod).isNotEqualTo(hNullBody);
    }

    @Test
    void auditLogRejectsMissingReasonNonSystemNullActorAndAllForbiddenPiiKeys() {
        AuditLogService audit = new AuditLogService(mock(JdbcClient.class), new ObjectMapper());
        UUID actor = UUID.randomUUID();

        assertThatThrownBy(() -> audit.record(actor, "OPS", "TEST", "TRANSFER", "1", null, null, "   ", 54384L, NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("reason");

        assertThatThrownBy(() -> audit.record(null, "OPS", "TEST", "TRANSFER", "1", null, null, "Valid reason", 54384L, NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("actorId");

        for (String piiKey : List.of("email", "EMAIL", "phone", "password", "passwordHash", "note", "fullName", "dob", "address", "iban", "ssn")) {
            assertThatThrownBy(() -> audit.record(
                    actor, "OPS", "TEST", "USER", "1",
                    null, Map.of(piiKey, "sensitive"), "Valid reason here", 54384L, NOW))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("PII");
        }
    }
}
