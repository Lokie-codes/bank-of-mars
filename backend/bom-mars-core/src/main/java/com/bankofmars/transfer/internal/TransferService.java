package com.bankofmars.transfer.internal;

import com.bankofmars.audit.AuditLogService;
import com.bankofmars.audit.MakerCheckerService;
import com.bankofmars.auth.security.AuthPrincipal;
import com.bankofmars.compliance.privacy.TransferNotesService;
import com.bankofmars.compliance.sanctions.SanctionsScreeningService;
import com.bankofmars.config.BomProperties;
import com.bankofmars.ledger.account.AccountRepository;
import com.bankofmars.ledger.account.AccountRepository.AccountRecord;
import com.bankofmars.ledger.account.SystemAccountResolver;
import com.bankofmars.ledger.idempotency.IdempotentTxRunner;
import com.bankofmars.ledger.idempotency.IdempotentTxRunner.HttpPayload;
import com.bankofmars.ledger.posting.JournalPoster;
import com.bankofmars.ledger.posting.JournalPoster.JournalLeg;
import com.bankofmars.outbox.OutboxAndNotificationService;
import com.bankofmars.shared.crypto.HashUtils;
import com.bankofmars.shared.domain.Currency;
import com.bankofmars.shared.domain.LedgerSide;
import com.bankofmars.shared.domain.TransferDirection;
import com.bankofmars.shared.domain.TransferStatus;
import com.bankofmars.shared.domain.ValueDate;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import com.bankofmars.time.math.CutoffAssignment;
import com.bankofmars.time.math.EphemerisSnapshot;
import com.bankofmars.time.service.TimeAndLinkService;
import com.bankofmars.transfer.domain.TransferStateMachine;
import com.bankofmars.transfer.quote.QuoteService;
import com.bankofmars.transfer.quote.QuoteService.TransferQuoteDto;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Core transfer command orchestrator covering:
 * <ul>
 *   <li>Instant Mars->Mars (single ACID tx, {@code 201 SETTLED})</li>
 *   <li>Async Mars->Earth ({@code 202 QUEUED_FOR_EARTH}, gross {@code EARTH_CLEARING_OUT})</li>
 *   <li>Async Earth->Mars ({@code 202 QUEUED_FOR_EARTH}, gross {@code EARTH_CLEARING_IN}, hashed share token)</li>
 *   <li>Pre-dispatch cancel and OPS-only compensating reversal (four-eyes maker-checker for settled cross-planet)</li>
 * </ul>
 * Queries, listing, causal journey timelines, and public tracking live in {@link TransferReadService}.
 */
@Service
public class TransferService {

    public record StructuredEtaDto(String earthUtc, double marsMsd, String marsMtc, String confidence) {}

    public record TransferDto(
            UUID id,
            String direction,
            String status,
            UUID fromAccountId,
            UUID toAccountId,
            String toEarthMasked,
            long amountMinor,
            long feeMinor,
            String currency,
            Long settlementAmountMinor,
            String settlementCurrency,
            String fxRate,
            String valueDate,
            long msdValueDate,
            Instant cancelWindowUntil,
            StructuredEtaDto eta,
            String failureCode,
            Instant createdAt,
            Instant settledAt
    ) {}

    public record JourneyEventDto(
            String state,
            Instant observedAtUtc,
            double observedAtMsd,
            String planet,
            String note
    ) {}

    public record TransferJourneyDto(
            UUID transferId,
            String direction,
            String status,
            Integer queuePosition,
            int lightTimeSeconds,
            Long distanceKm,
            StructuredEtaDto eta,
            List<JourneyEventDto> events
    ) {}

    public record ExecutionResult(boolean replayed, int httpStatus, String bodyJson, TransferDto dto) {}

    private static final Logger LOG = LoggerFactory.getLogger(TransferService.class);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Duration CANCEL_WINDOW = Duration.ofMinutes(11);

    private final JdbcClient jdbc;
    private final AccountRepository accountRepo;
    private final SystemAccountResolver systemAccounts;
    private final JournalPoster journalPoster;
    private final IdempotentTxRunner idempotentRunner;
    private final QuoteService quoteService;
    private final TimeAndLinkService timeAndLink;
    private final SanctionsScreeningService sanctions;
    private final TransferNotesService notesService;
    private final OutboxAndNotificationService outbox;
    private final AuditLogService auditLog;
    private final MakerCheckerService makerChecker;
    private final TransferReadService readService;
    private final BomProperties.LedgerProperties ledgerProps;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    public TransferService(
            JdbcClient jdbc,
            AccountRepository accountRepo,
            SystemAccountResolver systemAccounts,
            JournalPoster journalPoster,
            IdempotentTxRunner idempotentRunner,
            QuoteService quoteService,
            TimeAndLinkService timeAndLink,
            SanctionsScreeningService sanctions,
            TransferNotesService notesService,
            OutboxAndNotificationService outbox,
            AuditLogService auditLog,
            MakerCheckerService makerChecker,
            TransferReadService readService,
            BomProperties properties,
            Clock clock,
            MeterRegistry meterRegistry) {
        this.jdbc = jdbc;
        this.accountRepo = accountRepo;
        this.systemAccounts = systemAccounts;
        this.journalPoster = journalPoster;
        this.idempotentRunner = idempotentRunner;
        this.quoteService = quoteService;
        this.timeAndLink = timeAndLink;
        this.sanctions = sanctions;
        this.notesService = notesService;
        this.outbox = outbox;
        this.auditLog = auditLog;
        this.makerChecker = makerChecker;
        this.readService = readService;
        this.ledgerProps = properties.ledger();
        this.clock = clock;
        this.meterRegistry = meterRegistry;
    }

    public ExecutionResult createInternalM2M(
            AuthPrincipal principal, String idempotencyKey,
            UUID fromAccountId, UUID toAccountId, long amountMinor, String note, String requestHash) {
        return toExecutionResult(idempotentRunner.execute(
                principal.userId(), idempotencyKey, "POST", "/api/v1/transfers", requestHash,
                () -> executeInternalM2M(principal, idempotencyKey, fromAccountId, toAccountId, amountMinor, note)));
    }

    public ExecutionResult createMarsToEarth(
            AuthPrincipal principal, String idempotencyKey,
            UUID fromAccountId, String toEarthAccountToken, UUID quoteId, long amountMinor, String note, String requestHash) {
        return toExecutionResult(idempotentRunner.execute(
                principal.userId(), idempotencyKey, "POST", "/api/v1/transfers/earth", requestHash,
                () -> executeMarsToEarth(principal, idempotencyKey, fromAccountId, toEarthAccountToken, quoteId, amountMinor, note)));
    }

    public ExecutionResult createEarthToMars(
            AuthPrincipal principal, String idempotencyKey,
            UUID fromFundingInstrumentId, UUID toAccountId, UUID quoteId, long amountMinor, String currency, String note, String requestHash) {
        return toExecutionResult(idempotentRunner.execute(
                principal.userId(), idempotencyKey, "POST", "/api/v1/transfers/earth-to-mars", requestHash,
                () -> executeEarthToMars(principal, idempotencyKey, fromFundingInstrumentId, toAccountId, quoteId, amountMinor, currency, note)));
    }

    public ExecutionResult cancelBeforeDispatchIdempotent(
            AuthPrincipal principal, String idempotencyKey, UUID transferId, String reason, String requestHash) {
        String path = "/api/v1/transfers/" + transferId + "/cancel";
        return toExecutionResult(idempotentRunner.execute(
                principal.userId(), idempotencyKey, "POST", path, requestHash,
                () -> new HttpPayload<>(200, cancelBeforeDispatch(principal, transferId, reason))));
    }

    public ExecutionResult reverseTransferIdempotent(
            AuthPrincipal principal, String idempotencyKey, UUID transferId, String reason, String requestHash) {
        String path = "/api/v1/transfers/" + transferId + "/reverse";
        var outcome = idempotentRunner.execute(
                principal.userId(), idempotencyKey, "POST", path, requestHash,
                () -> {
                    Object result = reverseTransfer(principal, transferId, reason);
                    return new HttpPayload<>(result instanceof TransferDto ? 201 : 202, result);
                });
        TransferDto dto = outcome.body() instanceof TransferDto t ? t : null;
        return new ExecutionResult(outcome.replayed(), outcome.httpStatus(), outcome.bodyJson(), dto);
    }

    @Transactional
    public TransferDto cancelBeforeDispatch(AuthPrincipal principal, UUID transferId, String reason) {
        TransferDto existing = readService.findById(transferId)
                .orElseThrow(() -> DomainException.notFound("Transfer not found"));
        if (!principal.isOpsOrAdmin()) {
            UUID owner = jdbc.sql("SELECT initiated_by FROM transfers WHERE id = :id")
                    .param("id", transferId).query(UUID.class).single();
            if (!owner.equals(principal.userId())) {
                throw new DomainException(ErrorCode.FORBIDDEN, "Only the sender or OPS can cancel");
            }
        }
        TransferStatus current = TransferStatus.valueOf(existing.status());
        TransferStateMachine.requireTransition(current, TransferStatus.CANCELLED);

        Instant now = clock.instant();
        CutoffAssignment cutoff = timeAndLink.assignValueDate(now);
        ValueDate vd = new ValueDate(cutoff.earthValueDate(), existing.msdValueDate(), cutoff.cutoffRuleVersion());

        jdbc.sql("UPDATE transfers SET status = 'CANCELLED', updated_at = :now WHERE id = :id")
                .param("now", Timestamp.from(now)).param("id", transferId).update();
        jdbc.sql("UPDATE earth_settlements SET state = 'CANCELLED', updated_at = :now WHERE transfer_id = :id")
                .param("now", Timestamp.from(now)).param("id", transferId).update();

        // Compensating release of gross clearing funds
        if ("MARS_TO_EARTH".equals(existing.direction()) && existing.fromAccountId() != null) {
            UUID clrOut = systemAccounts.resolveShardedAccountId(
                    "MRS-SYS-EARTH-CLR-OUT", "EARTH_CLEARING_OUT", "MRS", transferId);
            List<JournalLeg> legs = new ArrayList<>();
            legs.add(new JournalLeg(clrOut, LedgerSide.DEBIT, existing.amountMinor(), Currency.MRS));
            addFeeDebitIfPositive(legs, transferId, existing.feeMinor());
            legs.add(new JournalLeg(existing.fromAccountId(), LedgerSide.CREDIT,
                    Math.addExact(existing.amountMinor(), existing.feeMinor()), Currency.MRS));
            journalPoster.postJournal(UUID.randomUUID(), transferId, "REVERSAL", transferId, vd, now, legs);
        }

        auditLog.record(principal.userId(), principal.isOpsOrAdmin() ? "OPS" : "CUSTOMER",
                "TRANSFER_CANCELLED_PRE_DISPATCH", "TRANSFER", transferId.toString(),
                Map.of("status", existing.status()), Map.of("status", "CANCELLED"),
                reason, vd.msdValueDate(), now);
        return readService.findById(transferId).orElseThrow();
    }

    @Transactional
    public Object reverseTransfer(AuthPrincipal principal, UUID transferId, String reason) {
        if (!principal.isOpsOrAdmin()) {
            throw new DomainException(ErrorCode.FORBIDDEN, "Only OPS or ADMIN can initiate reversals");
        }
        TransferDto existing = readService.findById(transferId)
                .orElseThrow(() -> DomainException.notFound("Transfer not found"));
        TransferStatus current = TransferStatus.valueOf(existing.status());
        TransferStateMachine.requireTransition(current, TransferStatus.REVERSED);

        // Settled cross-planet reversals require four-eyes maker-checker approval (ADR-009)
        if (!"MARS_TO_MARS".equals(existing.direction())) {
            return makerChecker.createPending(
                    "MANUAL_REVERSAL", "TRANSFER", transferId.toString(),
                    Map.of("transferId", transferId.toString()),
                    principal.userId(), reason, existing.msdValueDate());
        }

        Instant now = clock.instant();
        CutoffAssignment cutoff = timeAndLink.assignValueDate(now);
        ValueDate vd = new ValueDate(cutoff.earthValueDate(), cutoff.msdValueDate(), cutoff.cutoffRuleVersion());
        UUID revId = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO transfers (
                            id, initiated_by, direction, kind, status,
                            from_account_id, to_account_id, amount_minor, fee_minor, currency,
                            value_date, msd_value_date, cutoff_rule_version, idempotency_key,
                            reversal_of, settled_at, created_at, updated_at
                        ) VALUES (
                            :id, :uid, 'MARS_TO_MARS', 'REVERSAL', 'SETTLED',
                            :fromId, :toId, :amt, :fee, 'MRS',
                            :vd, :msd, :rule, :idem,
                            :revOf, :now, :now, :now
                        )
                        """)
                .param("id", revId)
                .param("uid", principal.userId())
                .param("fromId", existing.toAccountId())
                .param("toId", existing.fromAccountId())
                .param("amt", existing.amountMinor())
                .param("fee", existing.feeMinor())
                .param("vd", Date.valueOf(vd.earthDate()))
                .param("msd", vd.msdValueDate())
                .param("rule", vd.cutoffRuleVersion())
                .param("idem", "rev-" + revId)
                .param("revOf", transferId)
                .param("now", Timestamp.from(now))
                .update();

        List<JournalLeg> legs = new ArrayList<>();
        legs.add(new JournalLeg(existing.toAccountId(), LedgerSide.DEBIT, existing.amountMinor(), Currency.MRS));
        addFeeDebitIfPositive(legs, transferId, existing.feeMinor());
        legs.add(new JournalLeg(existing.fromAccountId(), LedgerSide.CREDIT,
                Math.addExact(existing.amountMinor(), existing.feeMinor()), Currency.MRS));
        journalPoster.postJournal(UUID.randomUUID(), revId, "REVERSAL", transferId, vd, now, legs);

        jdbc.sql("UPDATE transfers SET status = 'REVERSED', updated_at = :now WHERE id = :id")
                .param("now", Timestamp.from(now)).param("id", transferId).update();
        auditLog.record(principal.userId(), "OPS", "TRANSFER_REVERSED", "TRANSFER", transferId.toString(),
                Map.of("status", "SETTLED"), Map.of("status", "REVERSED", "reversalId", revId.toString()),
                reason, vd.msdValueDate(), now);
        return readService.findById(revId).orElseThrow();
    }

    public Optional<TransferDto> findById(UUID transferId) {
        return readService.findById(transferId);
    }

    public void requireReadable(AuthPrincipal principal, UUID transferId) {
        readService.requireReadable(principal, transferId);
    }

    public Optional<TransferDto> findVisibleById(AuthPrincipal principal, UUID transferId) {
        return readService.findVisibleById(principal, transferId);
    }

    public List<TransferDto> listVisible(
            UUID userId, boolean isStaff, String direction, String status, String search,
            Instant beforeCreatedAt, UUID beforeId, int limit) {
        return readService.listVisible(userId, isStaff, direction, status, search, beforeCreatedAt, beforeId, limit);
    }

    public TransferJourneyDto getJourneyById(UUID transferId, boolean sanitized) {
        return readService.getJourneyById(transferId, sanitized);
    }

    public TransferJourneyDto trackByShareToken(String rawToken) {
        return readService.trackByShareToken(rawToken);
    }

    private HttpPayload<TransferDto> executeInternalM2M(
            AuthPrincipal principal, String idempotencyKey,
            UUID fromAccountId, UUID toAccountId, long amountMinor, String note) {
        if (fromAccountId.equals(toAccountId)) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "Source and destination accounts must differ");
        }
        if (amountMinor <= 0) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "amountMinor must be > 0");
        }
        requireSourceAccountOwnedBy(fromAccountId, principal.userId());
        accountRepo.findById(toAccountId)
                .orElseThrow(() -> DomainException.notFound("Destination account not found"));

        Instant now = clock.instant();
        CutoffAssignment cutoff = timeAndLink.assignValueDate(now);
        ValueDate valueDate = new ValueDate(cutoff.earthValueDate(), cutoff.msdValueDate(), cutoff.cutoffRuleVersion());
        UUID transferId = UUID.randomUUID();
        long feeMinor = ledgerProps.flatM2mFeeMinor();
        long totalDebit = Math.addExact(amountMinor, feeMinor);

        jdbc.sql("""
                        INSERT INTO transfers (
                            id, initiated_by, direction, kind, status,
                            from_account_id, to_account_id, amount_minor, fee_minor, currency,
                            value_date, msd_value_date, cutoff_rule_version, idempotency_key,
                            settled_at, created_at, updated_at
                        ) VALUES (
                            :id, :uid, 'MARS_TO_MARS', 'INTERNAL', 'SETTLED',
                            :fromId, :toId, :amt, :fee, 'MRS',
                            :vd, :msd, :rule, :idem,
                            :now, :now, :now
                        )
                        """)
                .param("id", transferId)
                .param("uid", principal.userId())
                .param("fromId", fromAccountId)
                .param("toId", toAccountId)
                .param("amt", amountMinor)
                .param("fee", feeMinor)
                .param("vd", Date.valueOf(valueDate.earthDate()))
                .param("msd", valueDate.msdValueDate())
                .param("rule", valueDate.cutoffRuleVersion())
                .param("idem", idempotencyKey)
                .param("now", Timestamp.from(now))
                .update();

        screenAtCreationOrThrow(transferId, principal.userId(), toAccountId.toString(), now);

        List<JournalLeg> legs = new ArrayList<>();
        legs.add(new JournalLeg(fromAccountId, LedgerSide.DEBIT, totalDebit, Currency.MRS));
        legs.add(new JournalLeg(toAccountId, LedgerSide.CREDIT, amountMinor, Currency.MRS));
        addFeeCreditIfPositive(legs, transferId, feeMinor);
        journalPoster.postJournal(UUID.randomUUID(), transferId, "TRANSFER", transferId, valueDate, now, legs);

        recordSideEffects(transferId, principal.userId(), "MARS_TO_MARS", "SETTLED", "transfer.settled",
                "TRANSFER_M2M_SETTLED", Map.of("status", "SETTLED", "amountMinor", amountMinor, "feeMinor", feeMinor),
                "Local Mars-to-Mars instant transfer", note, "MRS", feeMinor, valueDate.msdValueDate(), now);

        TransferDto dto = new TransferDto(
                transferId, "MARS_TO_MARS", "SETTLED", fromAccountId, toAccountId, null,
                amountMinor, feeMinor, "MRS", amountMinor, "MRS", "1.00000000",
                valueDate.earthDate().toString(), valueDate.msdValueDate(), null, null, null, now, now);
        LOG.info("Settled instant M2M transfer={} amountMinor={} feeMinor={}", transferId, amountMinor, feeMinor);
        return new HttpPayload<>(201, dto);
    }

    private HttpPayload<TransferDto> executeMarsToEarth(
            AuthPrincipal principal, String idempotencyKey,
            UUID fromAccountId, String toEarthAccountToken, UUID quoteId, long amountMinor, String note) {
        requireSourceAccountOwnedBy(fromAccountId, principal.userId());
        TransferQuoteDto quote = quoteService.requireAndConsumeQuote(quoteId, principal.userId(), TransferDirection.MARS_TO_EARTH);
        if (quote.amountMinor() != amountMinor) {
            throw new DomainException(ErrorCode.VALIDATION_FAILED, "amountMinor does not match locked quote");
        }

        Instant now = clock.instant();
        CutoffAssignment cutoff = timeAndLink.assignValueDate(now);
        ValueDate valueDate = new ValueDate(cutoff.earthValueDate(), quote.msdValueDate(), cutoff.cutoffRuleVersion());
        EphemerisSnapshot eph = timeAndLink.ephemerisAt(now);
        UUID transferId = UUID.randomUUID();
        long feeMinor = quote.feeMinor();
        long totalDebit = Math.addExact(amountMinor, feeMinor);
        Instant cancelUntil = now.plus(CANCEL_WINDOW);
        String masked = toEarthAccountToken.length() >= 4
                ? "GB-****-" + toEarthAccountToken.substring(toEarthAccountToken.length() - 4)
                : "GB-****-XXXX";
        String shareHash = HashUtils.sha256Hex(generateShareToken());

        jdbc.sql("""
                        INSERT INTO transfers (
                            id, initiated_by, direction, kind, status,
                            from_account_id, to_earth_account_token, to_earth_masked, quote_id,
                            amount_minor, fee_minor, currency,
                            settlement_amount_minor, settlement_currency, fx_rate,
                            value_date, msd_value_date, cutoff_rule_version, idempotency_key,
                            share_token_hash, eta_earth_at, eta_mars_msd, cancel_window_until,
                            created_at, updated_at
                        ) VALUES (
                            :id, :uid, 'MARS_TO_EARTH', 'INTERPLANETARY', 'QUEUED_FOR_EARTH',
                            :fromId, :token, :masked, :quoteId,
                            :amt, :fee, 'MRS',
                            :settleAmt, :settleCurr, :fx,
                            :vd, :msd, :rule, :idem,
                            :shareHash, :etaUtc, :etaMsd, :cancelUntil,
                            :now, :now
                        )
                        """)
                .param("id", transferId)
                .param("uid", principal.userId())
                .param("fromId", fromAccountId)
                .param("token", toEarthAccountToken)
                .param("masked", masked)
                .param("quoteId", quoteId)
                .param("amt", amountMinor)
                .param("fee", feeMinor)
                .param("settleAmt", quote.settlementMinor())
                .param("settleCurr", quote.targetCurrency())
                .param("fx", new BigDecimal(quote.fxRate()))
                .param("vd", Date.valueOf(valueDate.earthDate()))
                .param("msd", valueDate.msdValueDate())
                .param("rule", valueDate.cutoffRuleVersion())
                .param("idem", idempotencyKey)
                .param("shareHash", shareHash)
                .param("etaUtc", Timestamp.from(quote.estimatedArriveAt()))
                .param("etaMsd", cutoff.marsInstant().msd())
                .param("cancelUntil", Timestamp.from(cancelUntil))
                .param("now", Timestamp.from(now))
                .update();

        screenAtCreationOrThrow(transferId, principal.userId(), toEarthAccountToken, now);

        // Gross clearing leg: DR Sender, CR EARTH_CLEARING_OUT, CR FEE_INCOME (ADR-004)
        UUID clrOut = systemAccounts.resolveShardedAccountId(
                "MRS-SYS-EARTH-CLR-OUT", "EARTH_CLEARING_OUT", "MRS", transferId);
        List<JournalLeg> legs = new ArrayList<>();
        legs.add(new JournalLeg(fromAccountId, LedgerSide.DEBIT, totalDebit, Currency.MRS));
        legs.add(new JournalLeg(clrOut, LedgerSide.CREDIT, amountMinor, Currency.MRS));
        addFeeCreditIfPositive(legs, transferId, feeMinor);
        journalPoster.postJournal(UUID.randomUUID(), transferId, "TRANSFER", transferId, valueDate, now, legs);

        insertEarthSettlement(transferId, "MARS_TO_EARTH", "bom-m2e-" + transferId, cancelUntil, eph, now);

        recordSideEffects(transferId, principal.userId(), "MARS_TO_EARTH", "QUEUED_FOR_EARTH", "transfer.queued",
                "TRANSFER_M2E_QUEUED", Map.of("status", "QUEUED_FOR_EARTH", "amountMinor", amountMinor),
                "Mars-to-Earth transfer queued for async settlement", note, "MRS", feeMinor, valueDate.msdValueDate(), now);

        TransferDto dto = new TransferDto(
                transferId, "MARS_TO_EARTH", "QUEUED_FOR_EARTH", fromAccountId, null, masked,
                amountMinor, feeMinor, "MRS", quote.settlementMinor(), quote.targetCurrency(), quote.fxRate(),
                valueDate.earthDate().toString(), valueDate.msdValueDate(), cancelUntil,
                buildEta(quote, cutoff), null, now, null);
        LOG.info("Queued M2E transfer={} amountMinor={} feeMinor={}", transferId, amountMinor, feeMinor);
        return new HttpPayload<>(202, dto);
    }

    private HttpPayload<TransferDto> executeEarthToMars(
            AuthPrincipal principal, String idempotencyKey,
            UUID fromFundingInstrumentId, UUID toAccountId, UUID quoteId, long amountMinor, String currency, String note) {
        var fi = accountRepo.findFundingInstrumentById(fromFundingInstrumentId)
                .orElseThrow(() -> DomainException.notFound("Funding instrument not found"));
        if (!fi.userId().equals(principal.userId())) {
            throw new DomainException(ErrorCode.FORBIDDEN, "You do not own this funding instrument");
        }
        accountRepo.findById(toAccountId).orElseThrow(() -> DomainException.notFound("Recipient account not found"));
        TransferQuoteDto quote = quoteService.requireAndConsumeQuote(quoteId, principal.userId(), TransferDirection.EARTH_TO_MARS);

        Instant now = clock.instant();
        CutoffAssignment cutoff = timeAndLink.assignValueDate(now);
        ValueDate valueDate = new ValueDate(cutoff.earthValueDate(), quote.msdValueDate(), cutoff.cutoffRuleVersion());
        EphemerisSnapshot eph = timeAndLink.ephemerisAt(now);
        UUID transferId = UUID.randomUUID();
        Instant cancelUntil = now.plus(CANCEL_WINDOW);
        String shareHash = HashUtils.sha256Hex(generateShareToken());

        jdbc.sql("""
                        INSERT INTO transfers (
                            id, initiated_by, direction, kind, status,
                            to_account_id, from_funding_instrument_id, quote_id,
                            amount_minor, fee_minor, currency,
                            settlement_amount_minor, settlement_currency, fx_rate,
                            value_date, msd_value_date, cutoff_rule_version, idempotency_key,
                            share_token_hash, eta_earth_at, eta_mars_msd, cancel_window_until,
                            created_at, updated_at
                        ) VALUES (
                            :id, :uid, 'EARTH_TO_MARS', 'INTERPLANETARY', 'QUEUED_FOR_EARTH',
                            :toId, :fiId, :quoteId,
                            :amt, :fee, :curr,
                            :settleAmt, :settleCurr, :fx,
                            :vd, :msd, :rule, :idem,
                            :shareHash, :etaUtc, :etaMsd, :cancelUntil,
                            :now, :now
                        )
                        """)
                .param("id", transferId)
                .param("uid", principal.userId())
                .param("toId", toAccountId)
                .param("fiId", fromFundingInstrumentId)
                .param("quoteId", quoteId)
                .param("amt", amountMinor)
                .param("fee", quote.feeMinor())
                .param("curr", currency)
                .param("settleAmt", quote.settlementMinor())
                .param("settleCurr", quote.targetCurrency())
                .param("fx", new BigDecimal(quote.fxRate()))
                .param("vd", Date.valueOf(valueDate.earthDate()))
                .param("msd", valueDate.msdValueDate())
                .param("rule", valueDate.cutoffRuleVersion())
                .param("idem", idempotencyKey)
                .param("shareHash", shareHash)
                .param("etaUtc", Timestamp.from(quote.estimatedArriveAt()))
                .param("etaMsd", cutoff.marsInstant().msd())
                .param("cancelUntil", Timestamp.from(cancelUntil))
                .param("now", Timestamp.from(now))
                .update();

        screenAtCreationOrThrow(transferId, principal.userId(), toAccountId.toString(), now);

        // Record inbound obligation in gross EARTH_CLEARING_IN (DR RESERVE_BACKING_MRS, CR EARTH_CLEARING_IN)
        UUID reserveMrs = systemAccounts.resolveSystemAccountId("RESERVE_BACKING_MRS", "MRS");
        UUID clrIn = systemAccounts.resolveShardedAccountId(
                "MRS-SYS-EARTH-CLR-IN", "EARTH_CLEARING_IN", "MRS", transferId);
        journalPoster.postJournal(UUID.randomUUID(), transferId, "TRANSFER", transferId, valueDate, now, List.of(
                new JournalLeg(reserveMrs, LedgerSide.DEBIT, quote.settlementMinor(), Currency.MRS),
                new JournalLeg(clrIn, LedgerSide.CREDIT, quote.settlementMinor(), Currency.MRS)));

        insertEarthSettlement(transferId, "EARTH_TO_MARS", "bom-e2m-" + transferId, cancelUntil, eph, now);

        recordSideEffects(transferId, principal.userId(), "EARTH_TO_MARS", "QUEUED_FOR_EARTH", "transfer.queued",
                "TRANSFER_E2M_QUEUED", Map.of("status", "QUEUED_FOR_EARTH", "settlementMinor", quote.settlementMinor()),
                "Earth-to-Mars transfer accepted", note, currency, quote.feeMinor(), valueDate.msdValueDate(), now);

        TransferDto dto = new TransferDto(
                transferId, "EARTH_TO_MARS", "QUEUED_FOR_EARTH", null, toAccountId, null,
                amountMinor, quote.feeMinor(), currency, quote.settlementMinor(), quote.targetCurrency(), quote.fxRate(),
                valueDate.earthDate().toString(), valueDate.msdValueDate(), cancelUntil,
                buildEta(quote, cutoff), null, now, null);
        LOG.info("Queued E2M transfer={} amountMinor={} currency={}", transferId, amountMinor, currency);
        return new HttpPayload<>(202, dto);
    }

    private AccountRecord requireSourceAccountOwnedBy(UUID accountId, UUID ownerId) {
        AccountRecord from = accountRepo.findById(accountId)
                .orElseThrow(() -> DomainException.notFound("Source account not found"));
        if (!from.userId().equals(ownerId)) {
            throw new DomainException(ErrorCode.FORBIDDEN, "You do not own the source account");
        }
        return from;
    }

    private void screenAtCreationOrThrow(UUID transferId, UUID userId, String counterpartyRef, Instant now) {
        var result = sanctions.screenAndRecord(
                transferId, userId, counterpartyRef, SanctionsScreeningService.Phase.CREATION, now);
        if (result != SanctionsScreeningService.Result.CLEAR) {
            throw new DomainException(ErrorCode.LIMIT_EXCEEDED, "Transfer held for compliance review");
        }
    }

    private void insertEarthSettlement(
            UUID transferId, String direction, String earthRef, Instant nextRetryAt, EphemerisSnapshot eph, Instant now) {
        jdbc.sql("""
                        INSERT INTO earth_settlements (
                            id, transfer_id, direction, state, priority, priority_verified,
                            attempts, max_attempts, next_retry_at, earth_ref,
                            distance_km, modelled_owlt_ms, created_at, updated_at
                        ) VALUES (
                            :id, :tid, :dir, 'QUEUED_FOR_EARTH', 30, FALSE,
                            0, 10, :nextRetry, :ref,
                            :distKm, :owltMs, :now, :now
                        )
                        """)
                .param("id", UUID.randomUUID())
                .param("tid", transferId)
                .param("dir", direction)
                .param("nextRetry", Timestamp.from(nextRetryAt))
                .param("ref", earthRef)
                .param("distKm", eph.distanceKm())
                .param("owltMs", eph.modelledOwltMs())
                .param("now", Timestamp.from(now))
                .update();
    }

    private void addFeeCreditIfPositive(List<JournalLeg> legs, UUID transferId, long feeMinor) {
        if (feeMinor > 0) {
            UUID feeAcct = systemAccounts.resolveShardedAccountId(
                    "MRS-SYS-FEE-INCOME", "FEE_INCOME", "MRS", transferId);
            legs.add(new JournalLeg(feeAcct, LedgerSide.CREDIT, feeMinor, Currency.MRS));
        }
    }

    private void addFeeDebitIfPositive(List<JournalLeg> legs, UUID transferId, long feeMinor) {
        if (feeMinor > 0) {
            UUID feeAcct = systemAccounts.resolveShardedAccountId(
                    "MRS-SYS-FEE-INCOME", "FEE_INCOME", "MRS", transferId);
            legs.add(new JournalLeg(feeAcct, LedgerSide.DEBIT, feeMinor, Currency.MRS));
        }
    }

    private void recordSideEffects(
            UUID transferId,
            UUID actorId,
            String direction,
            String status,
            String outboxEventType,
            String auditAction,
            Map<String, Object> auditAfter,
            String auditReason,
            String note,
            String currency,
            long feeMinor,
            long msdValueDate,
            Instant now) {
        notesService.saveEncryptedNote(transferId, note, now);
        outbox.enqueueEvent("TRANSFER", transferId, outboxEventType,
                Map.of("transferId", transferId.toString(), "direction", direction, "status", status), now);
        auditLog.record(actorId, "CUSTOMER", auditAction, "TRANSFER", transferId.toString(),
                null, auditAfter, auditReason, msdValueDate, now);
        recordTransferMetrics(direction, currency, status, feeMinor);
    }

    private void recordTransferMetrics(String direction, String currency, String status, long feeMinor) {
        if (meterRegistry == null) {
            return;
        }
        Counter.builder("bom.transfers.created.total")
                .tag("direction", direction)
                .tag("currency", currency)
                .tag("status", status)
                .register(meterRegistry)
                .increment();
        if (feeMinor > 0) {
            Counter.builder("bom.transfers.fees.minor.total")
                    .tag("direction", direction)
                    .tag("currency", currency)
                    .register(meterRegistry)
                    .increment(feeMinor);
        }
    }

    private static StructuredEtaDto buildEta(TransferQuoteDto quote, CutoffAssignment cutoff) {
        return new StructuredEtaDto(
                quote.estimatedArriveAt().toString(),
                cutoff.marsInstant().msd(),
                cutoff.marsInstant().mtcFormatted(),
                quote.conjunctionActive() ? "MORATORIUM_ESTIMATE" : "HIGH");
    }

    private static ExecutionResult toExecutionResult(IdempotentTxRunner.Outcome<TransferDto> outcome) {
        return new ExecutionResult(outcome.replayed(), outcome.httpStatus(), outcome.bodyJson(), outcome.body());
    }

    private static String generateShareToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
