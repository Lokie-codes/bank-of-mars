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
import com.bankofmars.ledger.idempotency.IdempotencyService;
import com.bankofmars.ledger.posting.JournalPoster;
import com.bankofmars.ledger.posting.JournalPoster.JournalLeg;
import com.bankofmars.outbox.OutboxAndNotificationService;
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
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Core transfer orchestrator covering:
 * - Instant Mars->Mars (single ACID tx, 201 SETTLED)
 * - Async Mars->Earth (202 QUEUED_FOR_EARTH, gross EARTH_CLEARING_OUT)
 * - Async Earth->Mars (202 QUEUED_FOR_EARTH, share token SHA-256 hashed)
 * - Pre-dispatch cancel & OPS-only compensating reversal (maker-checker for settled cross-planet)
 * - Causal journey & sanitized public /track/{shareToken}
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

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Duration CANCEL_WINDOW = Duration.ofMinutes(11);

    private final JdbcClient jdbc;
    private final AccountRepository accountRepo;
    private final SystemAccountResolver systemAccounts;
    private final JournalPoster journalPoster;
    private final IdempotencyService idempotency;
    private final QuoteService quoteService;
    private final TimeAndLinkService timeAndLink;
    private final SanctionsScreeningService sanctions;
    private final TransferNotesService notesService;
    private final OutboxAndNotificationService outbox;
    private final AuditLogService auditLog;
    private final MakerCheckerService makerChecker;
    private final BomProperties.LedgerProperties ledgerProps;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final TransactionTemplate txTemplate;

    public TransferService(
            JdbcClient jdbc,
            AccountRepository accountRepo,
            SystemAccountResolver systemAccounts,
            JournalPoster journalPoster,
            IdempotencyService idempotency,
            QuoteService quoteService,
            TimeAndLinkService timeAndLink,
            SanctionsScreeningService sanctions,
            TransferNotesService notesService,
            OutboxAndNotificationService outbox,
            AuditLogService auditLog,
            MakerCheckerService makerChecker,
            BomProperties properties,
            ObjectMapper objectMapper,
            Clock clock,
            PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.accountRepo = accountRepo;
        this.systemAccounts = systemAccounts;
        this.journalPoster = journalPoster;
        this.idempotency = idempotency;
        this.quoteService = quoteService;
        this.timeAndLink = timeAndLink;
        this.sanctions = sanctions;
        this.notesService = notesService;
        this.outbox = outbox;
        this.auditLog = auditLog;
        this.makerChecker = makerChecker;
        this.ledgerProps = properties.ledger();
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.txTemplate = new TransactionTemplate(txManager);
    }

    /**
     * NO outer @Transactional! Claims idempotency on its own short transaction first,
     * then executes the money-moving transaction using AT MOST 1 HikariCP connection per request
     * (prevents REQUIRES_NEW connection-pool deadlock under concurrent virtual threads).
     */
    public ExecutionResult createInternalM2M(
            AuthPrincipal principal, String idempotencyKey,
            UUID fromAccountId, UUID toAccountId, long amountMinor, String note, String requestHash) {
        var claim = idempotency.claim(principal.userId(), idempotencyKey, "POST", "/api/v1/transfers", requestHash);
        if (!claim.claimed()) {
            return new ExecutionResult(true, claim.replayStatus(), claim.replayBodyJson(), null);
        }
        try {
            return txTemplate.execute(status -> {
            if (fromAccountId.equals(toAccountId)) {
                throw new DomainException(ErrorCode.VALIDATION_FAILED, "Source and destination accounts must differ");
            }
            if (amountMinor <= 0) {
                throw new DomainException(ErrorCode.VALIDATION_FAILED, "amountMinor must be > 0");
            }
            AccountRecord from = accountRepo.findById(fromAccountId)
                    .orElseThrow(() -> DomainException.notFound("Source account not found"));
            AccountRecord to = accountRepo.findById(toAccountId)
                    .orElseThrow(() -> DomainException.notFound("Destination account not found"));
            if (!from.userId().equals(principal.userId())) {
                throw new DomainException(ErrorCode.FORBIDDEN, "You do not own the source account");
            }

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

            var sRes = sanctions.screenAndRecord(
                    transferId, principal.userId(), toAccountId.toString(),
                    SanctionsScreeningService.Phase.CREATION, now);
            if (sRes != SanctionsScreeningService.Result.CLEAR) {
                throw new DomainException(ErrorCode.LIMIT_EXCEEDED, "Transfer held for compliance review");
            }

            List<JournalLeg> legs = new ArrayList<>();
            legs.add(new JournalLeg(fromAccountId, LedgerSide.DEBIT, totalDebit, Currency.MRS));
            legs.add(new JournalLeg(toAccountId, LedgerSide.CREDIT, amountMinor, Currency.MRS));
            if (feeMinor > 0) {
                UUID feeAcct = systemAccounts.resolveShardedAccountId(
                        "MRS-SYS-FEE-INCOME", "FEE_INCOME", "MRS", transferId);
                legs.add(new JournalLeg(feeAcct, LedgerSide.CREDIT, feeMinor, Currency.MRS));
            }
            journalPoster.postJournal(UUID.randomUUID(), transferId, "TRANSFER", transferId, valueDate, now, legs);

            notesService.saveEncryptedNote(transferId, note, now);
            outbox.enqueueEvent("TRANSFER", transferId, "transfer.settled",
                    Map.of("transferId", transferId.toString(), "direction", "MARS_TO_MARS", "status", "SETTLED"), now);
            auditLog.record(principal.userId(), "CUSTOMER", "TRANSFER_M2M_SETTLED", "TRANSFER", transferId.toString(),
                    null, Map.of("status", "SETTLED", "amountMinor", amountMinor, "feeMinor", feeMinor),
                    "Local Mars-to-Mars instant transfer", valueDate.msdValueDate(), now);

            TransferDto dto = new TransferDto(
                    transferId, "MARS_TO_MARS", "SETTLED", fromAccountId, toAccountId, null,
                    amountMinor, feeMinor, "MRS", amountMinor, "MRS", "1.00000000",
                    valueDate.earthDate().toString(), valueDate.msdValueDate(), null, null, null, now, now);
            String json = toJson(dto);
            idempotency.completeInCurrentTx(principal.userId(), idempotencyKey, 201, json);
            return new ExecutionResult(false, 201, json, dto);
            });
        } catch (RuntimeException ex) {
            idempotency.releaseOnFailure(principal.userId(), idempotencyKey);
            throw ex;
        }
    }

    public ExecutionResult createMarsToEarth(
            AuthPrincipal principal, String idempotencyKey,
            UUID fromAccountId, String toEarthAccountToken, UUID quoteId, long amountMinor, String note, String requestHash) {
        var claim = idempotency.claim(principal.userId(), idempotencyKey, "POST", "/api/v1/transfers/earth", requestHash);
        if (!claim.claimed()) {
            return new ExecutionResult(true, claim.replayStatus(), claim.replayBodyJson(), null);
        }
        try {
            return txTemplate.execute(status -> {
            AccountRecord from = accountRepo.findById(fromAccountId)
                    .orElseThrow(() -> DomainException.notFound("Source account not found"));
            if (!from.userId().equals(principal.userId())) {
                throw new DomainException(ErrorCode.FORBIDDEN, "You do not own the source account");
            }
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
            String shareHash = sha256(generateShareToken());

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

            sanctions.screenAndRecord(transferId, principal.userId(), toEarthAccountToken,
                    SanctionsScreeningService.Phase.CREATION, now);

            // Gross clearing leg: DR Sender, CR EARTH_CLEARING_OUT, CR FEE_INCOME (ADR-004)
            UUID clrOut = systemAccounts.resolveShardedAccountId(
                    "MRS-SYS-EARTH-CLR-OUT", "EARTH_CLEARING_OUT", "MRS", transferId);
            List<JournalLeg> legs = new ArrayList<>();
            legs.add(new JournalLeg(fromAccountId, LedgerSide.DEBIT, totalDebit, Currency.MRS));
            legs.add(new JournalLeg(clrOut, LedgerSide.CREDIT, amountMinor, Currency.MRS));
            if (feeMinor > 0) {
                UUID feeAcct = systemAccounts.resolveShardedAccountId(
                        "MRS-SYS-FEE-INCOME", "FEE_INCOME", "MRS", transferId);
                legs.add(new JournalLeg(feeAcct, LedgerSide.CREDIT, feeMinor, Currency.MRS));
            }
            journalPoster.postJournal(UUID.randomUUID(), transferId, "TRANSFER", transferId, valueDate, now, legs);

            // Single source of truth for cross-planet dispatch (ADR-003)
            String earthRef = "bom-m2e-" + transferId;
            jdbc.sql("""
                            INSERT INTO earth_settlements (
                                id, transfer_id, direction, state, priority, priority_verified,
                                attempts, max_attempts, next_retry_at, earth_ref,
                                distance_km, modelled_owlt_ms, created_at, updated_at
                            ) VALUES (
                                :id, :tid, 'MARS_TO_EARTH', 'QUEUED_FOR_EARTH', 30, FALSE,
                                0, 10, :nextRetry, :ref,
                                :distKm, :owltMs, :now, :now
                            )
                            """)
                    .param("id", UUID.randomUUID())
                    .param("tid", transferId)
                    .param("nextRetry", Timestamp.from(cancelUntil))
                    .param("ref", earthRef)
                    .param("distKm", eph.distanceKm())
                    .param("owltMs", eph.modelledOwltMs())
                    .param("now", Timestamp.from(now))
                    .update();

            notesService.saveEncryptedNote(transferId, note, now);
            outbox.enqueueEvent("TRANSFER", transferId, "transfer.queued",
                    Map.of("transferId", transferId.toString(), "direction", "MARS_TO_EARTH", "status", "QUEUED_FOR_EARTH"), now);
            auditLog.record(principal.userId(), "CUSTOMER", "TRANSFER_M2E_QUEUED", "TRANSFER", transferId.toString(),
                    null, Map.of("status", "QUEUED_FOR_EARTH", "amountMinor", amountMinor),
                    "Mars-to-Earth transfer queued for async settlement", valueDate.msdValueDate(), now);

            StructuredEtaDto eta = new StructuredEtaDto(
                    quote.estimatedArriveAt().toString(),
                    cutoff.marsInstant().msd(),
                    cutoff.marsInstant().mtcFormatted(),
                    quote.conjunctionActive() ? "MORATORIUM_ESTIMATE" : "HIGH");
            TransferDto dto = new TransferDto(
                    transferId, "MARS_TO_EARTH", "QUEUED_FOR_EARTH", fromAccountId, null, masked,
                    amountMinor, feeMinor, "MRS", quote.settlementMinor(), quote.targetCurrency(), quote.fxRate(),
                    valueDate.earthDate().toString(), valueDate.msdValueDate(), cancelUntil, eta, null, now, null);
            String json = toJson(dto);
            idempotency.completeInCurrentTx(principal.userId(), idempotencyKey, 202, json);
            return new ExecutionResult(false, 202, json, dto);
            });
        } catch (RuntimeException ex) {
            idempotency.releaseOnFailure(principal.userId(), idempotencyKey);
            throw ex;
        }
    }

    public ExecutionResult createEarthToMars(
            AuthPrincipal principal, String idempotencyKey,
            UUID fromFundingInstrumentId, UUID toAccountId, UUID quoteId, long amountMinor, String currency, String note, String requestHash) {
        var claim = idempotency.claim(principal.userId(), idempotencyKey, "POST", "/api/v1/transfers/earth-to-mars", requestHash);
        if (!claim.claimed()) {
            return new ExecutionResult(true, claim.replayStatus(), claim.replayBodyJson(), null);
        }
        try {
            return txTemplate.execute(status -> {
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
            String shareHash = sha256(generateShareToken());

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

            sanctions.screenAndRecord(transferId, principal.userId(), toAccountId.toString(),
                    SanctionsScreeningService.Phase.CREATION, now);

            // Record inbound obligation in gross EARTH_CLEARING_IN (DR RESERVE_BACKING_MRS, CR EARTH_CLEARING_IN)
            UUID reserveMrs = systemAccounts.resolveSystemAccountId("RESERVE_BACKING_MRS", "MRS");
            UUID clrIn = systemAccounts.resolveShardedAccountId(
                    "MRS-SYS-EARTH-CLR-IN", "EARTH_CLEARING_IN", "MRS", transferId);
            journalPoster.postJournal(UUID.randomUUID(), transferId, "TRANSFER", transferId, valueDate, now, List.of(
                    new JournalLeg(reserveMrs, LedgerSide.DEBIT, quote.settlementMinor(), Currency.MRS),
                    new JournalLeg(clrIn, LedgerSide.CREDIT, quote.settlementMinor(), Currency.MRS)));

            jdbc.sql("""
                            INSERT INTO earth_settlements (
                                id, transfer_id, direction, state, priority, priority_verified,
                                attempts, max_attempts, next_retry_at, earth_ref,
                                distance_km, modelled_owlt_ms, created_at, updated_at
                            ) VALUES (
                                :id, :tid, 'EARTH_TO_MARS', 'QUEUED_FOR_EARTH', 30, FALSE,
                                0, 10, :nextRetry, :ref,
                                :distKm, :owltMs, :now, :now
                            )
                            """)
                    .param("id", UUID.randomUUID())
                    .param("tid", transferId)
                    .param("nextRetry", Timestamp.from(cancelUntil))
                    .param("ref", "bom-e2m-" + transferId)
                    .param("distKm", eph.distanceKm())
                    .param("owltMs", eph.modelledOwltMs())
                    .param("now", Timestamp.from(now))
                    .update();

            notesService.saveEncryptedNote(transferId, note, now);
            outbox.enqueueEvent("TRANSFER", transferId, "transfer.queued",
                    Map.of("transferId", transferId.toString(), "direction", "EARTH_TO_MARS", "status", "QUEUED_FOR_EARTH"), now);
            auditLog.record(principal.userId(), "CUSTOMER", "TRANSFER_E2M_QUEUED", "TRANSFER", transferId.toString(),
                    null, Map.of("status", "QUEUED_FOR_EARTH", "settlementMinor", quote.settlementMinor()),
                    "Earth-to-Mars transfer accepted", valueDate.msdValueDate(), now);

            StructuredEtaDto eta = new StructuredEtaDto(
                    quote.estimatedArriveAt().toString(),
                    cutoff.marsInstant().msd(),
                    cutoff.marsInstant().mtcFormatted(),
                    quote.conjunctionActive() ? "MORATORIUM_ESTIMATE" : "HIGH");
            TransferDto dto = new TransferDto(
                    transferId, "EARTH_TO_MARS", "QUEUED_FOR_EARTH", null, toAccountId, null,
                    amountMinor, quote.feeMinor(), currency, quote.settlementMinor(), quote.targetCurrency(), quote.fxRate(),
                    valueDate.earthDate().toString(), valueDate.msdValueDate(), cancelUntil, eta, null, now, null);
            String json = toJson(dto);
            idempotency.completeInCurrentTx(principal.userId(), idempotencyKey, 202, json);
            return new ExecutionResult(false, 202, json, dto);
            });
        } catch (RuntimeException ex) {
            idempotency.releaseOnFailure(principal.userId(), idempotencyKey);
            throw ex;
        }
    }

    @Transactional
    public TransferDto cancelBeforeDispatch(AuthPrincipal principal, UUID transferId, String reason) {
        TransferDto existing = findById(transferId)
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
            if (existing.feeMinor() > 0) {
                UUID feeAcct = systemAccounts.resolveShardedAccountId(
                        "MRS-SYS-FEE-INCOME", "FEE_INCOME", "MRS", transferId);
                legs.add(new JournalLeg(feeAcct, LedgerSide.DEBIT, existing.feeMinor(), Currency.MRS));
            }
            legs.add(new JournalLeg(existing.fromAccountId(), LedgerSide.CREDIT,
                    Math.addExact(existing.amountMinor(), existing.feeMinor()), Currency.MRS));
            journalPoster.postJournal(UUID.randomUUID(), transferId, "REVERSAL", transferId, vd, now, legs);
        }

        auditLog.record(principal.userId(), principal.isOpsOrAdmin() ? "OPS" : "CUSTOMER",
                "TRANSFER_CANCELLED_PRE_DISPATCH", "TRANSFER", transferId.toString(),
                Map.of("status", existing.status()), Map.of("status", "CANCELLED"),
                reason, vd.msdValueDate(), now);
        return findById(transferId).orElseThrow();
    }

    @Transactional
    public Object reverseTransfer(AuthPrincipal principal, UUID transferId, String reason) {
        if (!principal.isOpsOrAdmin()) {
            throw new DomainException(ErrorCode.FORBIDDEN, "Only OPS or ADMIN can initiate reversals");
        }
        TransferDto existing = findById(transferId)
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
        if (existing.feeMinor() > 0) {
            UUID feeAcct = systemAccounts.resolveShardedAccountId(
                    "MRS-SYS-FEE-INCOME", "FEE_INCOME", "MRS", transferId);
            legs.add(new JournalLeg(feeAcct, LedgerSide.DEBIT, existing.feeMinor(), Currency.MRS));
        }
        legs.add(new JournalLeg(existing.fromAccountId(), LedgerSide.CREDIT,
                Math.addExact(existing.amountMinor(), existing.feeMinor()), Currency.MRS));
        journalPoster.postJournal(UUID.randomUUID(), revId, "REVERSAL", transferId, vd, now, legs);

        jdbc.sql("UPDATE transfers SET status = 'REVERSED', updated_at = :now WHERE id = :id")
                .param("now", Timestamp.from(now)).param("id", transferId).update();
        auditLog.record(principal.userId(), "OPS", "TRANSFER_REVERSED", "TRANSFER", transferId.toString(),
                Map.of("status", "SETTLED"), Map.of("status", "REVERSED", "reversalId", revId.toString()),
                reason, vd.msdValueDate(), now);
        return findById(revId).orElseThrow();
    }

    public Optional<TransferDto> findById(UUID transferId) {
        return jdbc.sql("""
                        SELECT id, direction, status, from_account_id, to_account_id, to_earth_masked,
                               amount_minor, fee_minor, currency, settlement_amount_minor, settlement_currency,
                               fx_rate, value_date, msd_value_date, cancel_window_until,
                               eta_earth_at, eta_mars_msd, failure_code, created_at, settled_at
                        FROM transfers
                        WHERE id = :id
                        """)
                .param("id", transferId)
                .query(TransferService::mapTransfer)
                .optional();
    }

    public List<TransferDto> listVisible(UUID userId, boolean isStaff, String direction, String status, int limit) {
        StringBuilder sql = new StringBuilder("""
                SELECT id, direction, status, from_account_id, to_account_id, to_earth_masked,
                       amount_minor, fee_minor, currency, settlement_amount_minor, settlement_currency,
                       fx_rate, value_date, msd_value_date, cancel_window_until,
                       eta_earth_at, eta_mars_msd, failure_code, created_at, settled_at
                FROM transfers
                WHERE 1=1
                """);
        if (!isStaff) {
            sql.append(" AND initiated_by = :uid");
        }
        if (direction != null && !direction.isBlank()) {
            sql.append(" AND direction = :dir");
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND status = :status");
        }
        sql.append(" ORDER BY created_at DESC LIMIT :limit");
        var spec = jdbc.sql(sql.toString()).param("limit", limit);
        if (!isStaff) spec = spec.param("uid", userId);
        if (direction != null && !direction.isBlank()) spec = spec.param("dir", direction);
        if (status != null && !status.isBlank()) spec = spec.param("status", status);
        return spec.query(TransferService::mapTransfer).list();
    }

    public TransferJourneyDto getJourneyById(UUID transferId, boolean sanitized) {
        TransferDto t = findById(transferId).orElseThrow(() -> DomainException.notFound("Transfer not found"));
        EphemerisSnapshot eph = timeAndLink.ephemerisAt(t.createdAt());
        List<JourneyEventDto> events = List.of(new JourneyEventDto(
                t.status(), t.createdAt(), t.msdValueDate(),
                "EARTH_TO_MARS".equals(t.direction()) ? "EARTH" : "MARS",
                "Current causally verified state"));
        return new TransferJourneyDto(
                sanitized ? null : t.id(),
                t.direction(),
                t.status(),
                null,
                "MARS_TO_MARS".equals(t.direction()) ? 0 : eph.oneWayLightTimeSeconds(),
                "MARS_TO_MARS".equals(t.direction()) ? null : eph.distanceKm(),
                t.eta(),
                events);
    }

    public TransferJourneyDto trackByShareToken(String rawToken) {
        String hash = sha256(rawToken);
        UUID transferId = jdbc.sql("SELECT id FROM transfers WHERE share_token_hash = :hash")
                .param("hash", hash)
                .query(UUID.class)
                .optional()
                .orElseThrow(() -> DomainException.notFound("Tracking link not found"));
        return getJourneyById(transferId, true);
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize transfer response", e);
        }
    }

    private static String generateShareToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static TransferDto mapTransfer(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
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
                fx == null ? null : com.bankofmars.shared.domain.Money.formatFxRate(fx),
                rs.getDate("value_date").toLocalDate().toString(),
                rs.getLong("msd_value_date"),
                cancelTs == null ? null : cancelTs.toInstant(),
                eta,
                rs.getString("failure_code"),
                rs.getTimestamp("created_at").toInstant(),
                settledTs == null ? null : settledTs.toInstant());
    }
}
