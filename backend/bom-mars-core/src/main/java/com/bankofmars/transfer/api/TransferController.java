package com.bankofmars.transfer.api;

import com.bankofmars.auth.ratelimit.RedisRateLimiter;
import com.bankofmars.auth.security.AuthPrincipal;
import com.bankofmars.auth.security.OwnershipGuard;
import com.bankofmars.ledger.idempotency.IdempotencyService;
import com.bankofmars.shared.domain.Currency;
import com.bankofmars.shared.domain.TransferDirection;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.pagination.CursorCodec;
import com.bankofmars.shared.pagination.CursorCodec.CompositeCursor;
import com.bankofmars.shared.pagination.PageResponse;
import com.bankofmars.shared.web.PaginationSupport;
import com.bankofmars.shared.web.RateLimitHeaders;
import com.bankofmars.transfer.internal.TransferService;
import com.bankofmars.transfer.internal.TransferService.ExecutionResult;
import com.bankofmars.transfer.internal.TransferService.TransferDto;
import com.bankofmars.transfer.internal.TransferService.TransferJourneyDto;
import com.bankofmars.transfer.quote.QuoteService;
import com.bankofmars.transfer.quote.QuoteService.TransferQuoteDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Transfers", description = "Quotes, instant M2M, async Ed25519 M2E/E2M transfers, journeys, cancel, and reversal (user-scoped Idempotency-Key)")
public class TransferController {

    public record QuoteRequest(
            @NotBlank @Pattern(regexp = "^(MARS_TO_MARS|MARS_TO_EARTH|EARTH_TO_MARS)$") String direction,
            @NotBlank @Pattern(regexp = "^(MRS|USD|GBP)$") String sourceCurrency,
            @NotBlank @Pattern(regexp = "^(MRS|USD|GBP)$") String targetCurrency,
            @Min(1) long amountMinor
    ) {}

    public record InternalTransferRequest(
            @NotNull UUID fromAccountId,
            @NotNull UUID toAccountId,
            @Min(1) long amountMinor,
            @NotBlank @Pattern(regexp = "^MRS$") String currency,
            @Size(max = 280) String note
    ) {}

    public record MarsToEarthRequest(
            @NotNull UUID fromAccountId,
            @NotBlank @Size(min = 8, max = 128) String toEarthAccountToken,
            @NotNull UUID quoteId,
            @Min(1) long amountMinor,
            @NotBlank @Pattern(regexp = "^MRS$") String currency,
            @Size(max = 280) String note
    ) {}

    public record EarthToMarsRequest(
            @NotNull UUID fromFundingInstrumentId,
            @NotNull UUID toAccountId,
            @NotNull UUID quoteId,
            @Min(1) long amountMinor,
            @NotBlank @Pattern(regexp = "^(USD|GBP|MRS)$") String currency,
            @Size(max = 280) String note
    ) {}

    public record ReasonRequest(@NotBlank @Size(min = 10, max = 500) String reason) {}

    private final TransferService transferService;
    private final QuoteService quoteService;
    private final IdempotencyService idempotency;
    private final OwnershipGuard ownershipGuard;
    private final RedisRateLimiter rateLimiter;

    public TransferController(
            TransferService transferService,
            QuoteService quoteService,
            IdempotencyService idempotency,
            OwnershipGuard ownershipGuard,
            RedisRateLimiter rateLimiter) {
        this.transferService = transferService;
        this.quoteService = quoteService;
        this.idempotency = idempotency;
        this.ownershipGuard = ownershipGuard;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/transfers/quote")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(
            summary = "Create a transfer quote",
            description = "Returns locked FX rate (8dp string), fee, cut-off rollover (afterCutoff / msdValueDate), active conjunction warning, and light-time ETA.")
    @ApiResponse(responseCode = "201", description = "Quote created")
    public TransferQuoteDto createQuote(@Valid @RequestBody QuoteRequest req) {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        return quoteService.createQuote(
                principal.userId(),
                TransferDirection.valueOf(req.direction()),
                Currency.valueOf(req.sourceCurrency()),
                Currency.valueOf(req.targetCurrency()),
                req.amountMinor());
    }

    @PostMapping(value = "/transfers", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "Create instant Mars-to-Mars transfer",
            description = "Settles synchronously in a single PostgreSQL ACID transaction with ordered row locks. Requires user-scoped Idempotency-Key (30-day TTL).")
    @ApiResponse(responseCode = "201", description = "Transfer settled (or idempotently replayed)")
    @ApiResponse(responseCode = "409", description = "Idempotency conflict or in progress")
    @ApiResponse(responseCode = "422", description = "Insufficient funds or invalid transfer rule")
    public ResponseEntity<String> createInternal(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody InternalTransferRequest req,
            HttpServletResponse res) {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        long rem = rateLimiter.checkOrThrow("money", principal.userId().toString(), rateLimiter.moneyLimitPerMinute());
        res.setHeader(RateLimitHeaders.RATE_LIMIT_REMAINING, String.valueOf(rem));
        String hash = idempotency.computeRequestHash("POST", "/api/v1/transfers",
                req.fromAccountId() + "|" + req.toAccountId() + "|" + req.amountMinor() + "|" + req.currency());
        ExecutionResult result = transferService.createInternalM2M(
                principal, idempotencyKey, req.fromAccountId(), req.toAccountId(), req.amountMinor(), req.note(), hash);
        return ResponseEntity.status(result.httpStatus()).contentType(MediaType.APPLICATION_JSON).body(result.bodyJson());
    }

    @PostMapping(value = "/transfers/earth", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "Queue Mars-to-Earth interplanetary transfer",
            description = "Returns 202 Accepted, books gross EARTH_CLEARING_OUT, screens sanctions, and opens an 11-minute pre-dispatch cancel window. Requires Idempotency-Key.")
    @ApiResponse(responseCode = "202", description = "Transfer queued for Earth dispatch (or idempotently replayed)")
    @ApiResponse(responseCode = "409", description = "Idempotency conflict or in progress")
    @ApiResponse(responseCode = "422", description = "Insufficient funds, expired quote, or sanctions hold")
    public ResponseEntity<String> createMarsToEarth(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody MarsToEarthRequest req,
            HttpServletResponse res) {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        long rem = rateLimiter.checkOrThrow("money", principal.userId().toString(), rateLimiter.moneyLimitPerMinute());
        res.setHeader(RateLimitHeaders.RATE_LIMIT_REMAINING, String.valueOf(rem));
        String hash = idempotency.computeRequestHash("POST", "/api/v1/transfers/earth",
                req.fromAccountId() + "|" + req.toEarthAccountToken() + "|" + req.quoteId() + "|" + req.amountMinor());
        ExecutionResult result = transferService.createMarsToEarth(
                principal, idempotencyKey, req.fromAccountId(), req.toEarthAccountToken(),
                req.quoteId(), req.amountMinor(), req.note(), hash);
        return ResponseEntity.status(result.httpStatus()).contentType(MediaType.APPLICATION_JSON).body(result.bodyJson());
    }

    @PostMapping(value = "/transfers/earth-to-mars", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "Queue Earth-to-Mars interplanetary transfer",
            description = "Returns 202 Accepted, books gross EARTH_CLEARING_IN, and converts USD/GBP funding instruments to MRS using the locked quote. Requires Idempotency-Key.")
    @ApiResponse(responseCode = "202", description = "Transfer queued (or idempotently replayed)")
    @ApiResponse(responseCode = "409", description = "Idempotency conflict or in progress")
    @ApiResponse(responseCode = "422", description = "Expired quote or sanctions hold")
    public ResponseEntity<String> createEarthToMars(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody EarthToMarsRequest req,
            HttpServletResponse res) {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        long rem = rateLimiter.checkOrThrow("money", principal.userId().toString(), rateLimiter.moneyLimitPerMinute());
        res.setHeader(RateLimitHeaders.RATE_LIMIT_REMAINING, String.valueOf(rem));
        String hash = idempotency.computeRequestHash("POST", "/api/v1/transfers/earth-to-mars",
                req.fromFundingInstrumentId() + "|" + req.toAccountId() + "|" + req.quoteId() + "|" + req.amountMinor() + "|" + req.currency());
        ExecutionResult result = transferService.createEarthToMars(
                principal, idempotencyKey, req.fromFundingInstrumentId(), req.toAccountId(),
                req.quoteId(), req.amountMinor(), req.currency(), req.note(), hash);
        return ResponseEntity.status(result.httpStatus()).contentType(MediaType.APPLICATION_JSON).body(result.bodyJson());
    }

    @GetMapping("/transfers")
    @Operation(
            summary = "List visible transfers (keyset paginated)",
            description = "Returns caller-owned transfers (or all transfers for staff) ordered by (created_at DESC, id DESC) with opaque Base64URL cursor pagination.")
    public PageResponse<TransferDto> listTransfers(
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String direction,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search) {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        int clamped = PaginationSupport.clampLimit(limit, 100);
        CompositeCursor decoded = PaginationSupport.decodeCompositeOrBadRequest(cursor);
        List<TransferDto> fetched = transferService.listVisible(
                principal.userId(),
                principal.isStaff(),
                direction,
                status,
                search,
                decoded == null ? null : decoded.timestamp(),
                decoded == null ? null : decoded.id(),
                clamped + 1);
        return PaginationSupport.slicePage(
                fetched, clamped, t -> CursorCodec.encodeComposite(t.createdAt(), t.id()));
    }

    @GetMapping("/transfers/{id}")
    @Operation(summary = "Get transfer details", description = "Owner or staff only (BOLA protected).")
    public TransferDto getTransfer(@PathVariable UUID id) {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        return transferService.findVisibleById(principal, id)
                .orElseThrow(() -> DomainException.notFound("Transfer not found"));
    }

    @GetMapping("/transfers/{id}/journey")
    @Operation(summary = "Get causally ordered transfer journey timeline")
    public TransferJourneyDto getJourney(@PathVariable UUID id) {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        transferService.requireReadable(principal, id);
        return transferService.getJourneyById(id, false);
    }

    @GetMapping("/track/{shareToken}")
    @SecurityRequirements
    @Tag(name = "Public")
    @Operation(
            summary = "Track a shared interplanetary transfer (read-only, no PII)",
            description = "Unauthenticated capability-token endpoint returning sanitized journey state without exposing account IDs or PII.")
    public TransferJourneyDto trackShared(@PathVariable String shareToken) {
        return transferService.trackByShareToken(shareToken);
    }

    @PostMapping(value = "/transfers/{id}/cancel", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "Cancel a queued transfer before dispatch",
            description = "Releases gross clearing funds via compensating journal. Enforces user-scoped Idempotency-Key replay.")
    @ApiResponse(responseCode = "200", description = "Transfer cancelled (or idempotently replayed)")
    @ApiResponse(responseCode = "409", description = "Idempotency conflict or invalid state transition")
    public ResponseEntity<String> cancel(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @PathVariable UUID id,
            @Valid @RequestBody ReasonRequest req) {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        String hash = idempotency.computeRequestHash("POST", "/api/v1/transfers/" + id + "/cancel", req.reason());
        ExecutionResult result = transferService.cancelBeforeDispatchIdempotent(
                principal, idempotencyKey, id, req.reason(), hash);
        return ResponseEntity.status(result.httpStatus()).contentType(MediaType.APPLICATION_JSON).body(result.bodyJson());
    }

    @PostMapping(value = "/transfers/{id}/reverse", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "Reverse a settled transfer (OPS/ADMIN only)",
            description = "Posts compensating reversal for M2M (201) or opens four-eyes maker-checker approval for cross-planet transfers (202). Enforces user-scoped Idempotency-Key replay.")
    @ApiResponse(responseCode = "201", description = "Internal M2M reversal settled (or replayed)")
    @ApiResponse(responseCode = "202", description = "Cross-planet reversal pending maker-checker approval (or replayed)")
    @ApiResponse(responseCode = "409", description = "Idempotency conflict or invalid state transition")
    public ResponseEntity<String> reverse(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @PathVariable UUID id,
            @Valid @RequestBody ReasonRequest req) {
        AuthPrincipal principal = ownershipGuard.requireAnyRole("OPS", "ADMIN");
        String hash = idempotency.computeRequestHash("POST", "/api/v1/transfers/" + id + "/reverse", req.reason());
        ExecutionResult result = transferService.reverseTransferIdempotent(
                principal, idempotencyKey, id, req.reason(), hash);
        return ResponseEntity.status(result.httpStatus()).contentType(MediaType.APPLICATION_JSON).body(result.bodyJson());
    }
}
