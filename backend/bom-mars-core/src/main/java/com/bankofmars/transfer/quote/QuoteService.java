package com.bankofmars.transfer.quote;

import com.bankofmars.config.BomProperties;
import com.bankofmars.shared.domain.Currency;
import com.bankofmars.shared.domain.Money;
import com.bankofmars.shared.domain.TransferDirection;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import com.bankofmars.time.math.CutoffAssignment;
import com.bankofmars.time.service.TimeAndLinkService;
import com.bankofmars.time.service.TimeAndLinkService.LinkStateSnapshot;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Pre-confirm quote service ("honesty before click"):
 * locks FX rate (banker's rounding half-even), flat corridor fee, cut-off rollover,
 * solar conjunction flag, and light-time ETA for 5 minutes.
 */
@Service
public class QuoteService {

    public record TransferQuoteDto(
            UUID quoteId,
            String direction,
            String sourceCurrency,
            String targetCurrency,
            long amountMinor,
            long feeMinor,
            String fxRate,
            long settlementMinor,
            String valueDate,
            long msdValueDate,
            boolean afterCutoff,
            boolean conjunctionActive,
            Integer lightTimeSeconds,
            Instant estimatedDepartAt,
            Instant estimatedArriveAt,
            Instant expiresAt
    ) {}

    private static final Duration QUOTE_TTL = Duration.ofMinutes(5);
    private static final Duration CANCEL_WINDOW = Duration.ofMinutes(11);
    private static final Duration MARS_PROCESSING = Duration.ofSeconds(30);

    private final JdbcClient jdbc;
    private final TimeAndLinkService timeAndLink;
    private final BomProperties.LedgerProperties ledgerProps;
    private final Clock clock;

    public QuoteService(
            JdbcClient jdbc,
            TimeAndLinkService timeAndLink,
            BomProperties properties,
            Clock clock) {
        this.jdbc = jdbc;
        this.timeAndLink = timeAndLink;
        this.ledgerProps = properties.ledger();
        this.clock = clock;
    }

    public TransferQuoteDto createQuote(
            UUID userId, TransferDirection direction, Currency sourceCurr, Currency targetCurr, long amountMinor) {
        if (amountMinor <= 0) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "amountMinor must be > 0");
        }
        if (amountMinor > ledgerProps.maxTransferAmountMinor()) {
            throw new DomainException(ErrorCode.LIMIT_EXCEEDED, "Amount exceeds per-transfer limit");
        }
        Instant now = clock.instant();
        CutoffAssignment cutoff = timeAndLink.assignValueDate(now);
        LinkStateSnapshot link = timeAndLink.linkStateAt(now);
        boolean conjunction = "MORATORIUM".equals(link.status());

        BigDecimal fxRate = lookupFxRate(sourceCurr, targetCurr);
        Money sourceMoney = new Money(amountMinor, sourceCurr);
        long settlementMinor = sourceCurr == targetCurr
                ? amountMinor
                : sourceMoney.convertWithRate(fxRate, targetCurr).converted().minorUnits();
        if (settlementMinor <= 0) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "Converted settlement amount must be > 0");
        }

        long feeMinor = switch (direction) {
            case MARS_TO_MARS -> ledgerProps.flatM2mFeeMinor();
            case MARS_TO_EARTH -> ledgerProps.flatM2eFeeMinor();
            case EARTH_TO_MARS -> ledgerProps.flatE2mFeeMinor();
        };

        Integer lightTimeSec = direction == TransferDirection.MARS_TO_MARS ? 0 : link.oneWayLightTimeSeconds();
        Instant departAt = direction == TransferDirection.MARS_TO_MARS
                ? now
                : (conjunction && link.moratoriumEndsAt() != null ? link.moratoriumEndsAt() : now.plus(CANCEL_WINDOW));
        Instant arriveAt = direction == TransferDirection.MARS_TO_MARS
                ? now
                : departAt.plusSeconds(lightTimeSec * 2L).plus(MARS_PROCESSING);
        Instant expiresAt = now.plus(QUOTE_TTL);

        UUID quoteId = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO transfer_quotes (
                            id, user_id, direction, source_currency, target_currency,
                            amount_minor, fee_minor, fx_rate, settlement_minor,
                            msd_value_date, value_date, after_cutoff, conjunction_active,
                            estimated_depart_at, estimated_arrive_at, light_time_seconds,
                            cutoff_rule_version, expires_at, created_at
                        ) VALUES (
                            :id, :uid, :dir, :srcCurr, :tgtCurr,
                            :amt, :fee, :fx, :settle,
                            :msd, :vd, :after, :conj,
                            :depart, :arrive, :owlt,
                            :rule, :exp, :now
                        )
                        """)
                .param("id", quoteId)
                .param("uid", userId)
                .param("dir", direction.name())
                .param("srcCurr", sourceCurr.name())
                .param("tgtCurr", targetCurr.name())
                .param("amt", amountMinor)
                .param("fee", feeMinor)
                .param("fx", fxRate)
                .param("settle", settlementMinor)
                .param("msd", cutoff.msdValueDate())
                .param("vd", Date.valueOf(cutoff.earthValueDate()))
                .param("after", cutoff.afterCutoff())
                .param("conj", conjunction)
                .param("depart", Timestamp.from(departAt))
                .param("arrive", Timestamp.from(arriveAt))
                .param("owlt", lightTimeSec)
                .param("rule", cutoff.cutoffRuleVersion())
                .param("exp", Timestamp.from(expiresAt))
                .param("now", Timestamp.from(now))
                .update();

        return new TransferQuoteDto(
                quoteId, direction.name(), sourceCurr.name(), targetCurr.name(),
                amountMinor, feeMinor, Money.formatFxRate(fxRate), settlementMinor,
                cutoff.earthValueDate().toString(), cutoff.msdValueDate(),
                cutoff.afterCutoff(), conjunction, lightTimeSec,
                departAt, arriveAt, expiresAt);
    }

    private record QuoteRow(
            UUID id,
            UUID userId,
            String direction,
            String sourceCurrency,
            String targetCurrency,
            long amountMinor,
            long feeMinor,
            BigDecimal fxRate,
            long settlementMinor,
            String valueDate,
            long msdValueDate,
            boolean afterCutoff,
            boolean conjunctionActive,
            Integer lightTimeSeconds,
            Instant estimatedDepartAt,
            Instant estimatedArriveAt,
            Instant expiresAt,
            Timestamp consumedAt
    ) {}

    public TransferQuoteDto requireAndConsumeQuote(UUID quoteId, UUID userId, TransferDirection expectedDir) {
        Instant now = clock.instant();
        QuoteRow r = jdbc.sql("""
                        SELECT id, user_id, direction, source_currency, target_currency,
                               amount_minor, fee_minor, fx_rate, settlement_minor,
                               value_date, msd_value_date, after_cutoff, conjunction_active,
                               light_time_seconds, estimated_depart_at, estimated_arrive_at,
                               expires_at, consumed_at
                        FROM transfer_quotes
                        WHERE id = :id
                        FOR UPDATE
                        """)
                .param("id", quoteId)
                .query((rs, rowNum) -> {
                    Timestamp dep = rs.getTimestamp("estimated_depart_at");
                    Timestamp arr = rs.getTimestamp("estimated_arrive_at");
                    return new QuoteRow(
                            rs.getObject("id", UUID.class),
                            rs.getObject("user_id", UUID.class),
                            rs.getString("direction"),
                            rs.getString("source_currency"),
                            rs.getString("target_currency"),
                            rs.getLong("amount_minor"),
                            rs.getLong("fee_minor"),
                            rs.getBigDecimal("fx_rate"),
                            rs.getLong("settlement_minor"),
                            rs.getDate("value_date").toLocalDate().toString(),
                            rs.getLong("msd_value_date"),
                            rs.getBoolean("after_cutoff"),
                            rs.getBoolean("conjunction_active"),
                            (Integer) rs.getObject("light_time_seconds"),
                            dep == null ? null : dep.toInstant(),
                            arr == null ? null : arr.toInstant(),
                            rs.getTimestamp("expires_at").toInstant(),
                            rs.getTimestamp("consumed_at"));
                })
                .optional()
                .orElseThrow(() -> DomainException.notFound("Quote not found"));

        if (!userId.equals(r.userId())) {
            throw new DomainException(ErrorCode.FORBIDDEN, "Quote belongs to another user");
        }
        if (!expectedDir.name().equals(r.direction())) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "Quote direction mismatch");
        }
        if (r.consumedAt() != null) {
            throw new DomainException(ErrorCode.ILLEGAL_STATE_TRANSITION, "Quote already consumed");
        }
        if (!r.expiresAt().isAfter(now)) {
            throw new DomainException(ErrorCode.QUOTE_EXPIRED, "Quote has expired; please request a new quote");
        }
        jdbc.sql("UPDATE transfer_quotes SET consumed_at = :now WHERE id = :id")
                .param("now", Timestamp.from(now))
                .param("id", quoteId)
                .update();

        return new TransferQuoteDto(
                r.id(), r.direction(), r.sourceCurrency(), r.targetCurrency(),
                r.amountMinor(), r.feeMinor(), Money.formatFxRate(r.fxRate()), r.settlementMinor(),
                r.valueDate(), r.msdValueDate(), r.afterCutoff(), r.conjunctionActive(),
                r.lightTimeSeconds(), r.estimatedDepartAt(), r.estimatedArriveAt(), r.expiresAt());
    }

    private BigDecimal lookupFxRate(Currency base, Currency quote) {
        if (base == quote) {
            return BigDecimal.ONE;
        }
        var direct = jdbc.sql("""
                        SELECT rate FROM exchange_rates
                        WHERE base_currency = :b AND quote_currency = :q
                        ORDER BY effective_at DESC
                        LIMIT 1
                        """)
                .param("b", base.name())
                .param("q", quote.name())
                .query(BigDecimal.class)
                .optional();
        if (direct.isPresent()) {
            return direct.get();
        }
        // GBP -> USD -> UNI (1 UNI = 1.00 USD peg)
        if (base == Currency.GBP && quote == Currency.UNI) {
            return lookupFxRate(Currency.GBP, Currency.USD);
        }
        if (base == Currency.UNI && quote == Currency.GBP) {
            return lookupFxRate(Currency.USD, Currency.GBP);
        }
        throw new DomainException(ErrorCode.VALIDATION_FAILED, "No FX rate available for " + base + "/" + quote);
    }
}
