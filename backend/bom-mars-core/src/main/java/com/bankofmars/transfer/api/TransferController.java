package com.bankofmars.transfer.api;

import com.bankofmars.auth.ratelimit.RedisRateLimiter;
import com.bankofmars.auth.security.AuthPrincipal;
import com.bankofmars.auth.security.OwnershipGuard;
import com.bankofmars.ledger.idempotency.IdempotencyService;
import com.bankofmars.shared.domain.Currency;
import com.bankofmars.shared.domain.TransferDirection;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.pagination.PageResponse;
import com.bankofmars.shared.web.RateLimitHeaders;
import com.bankofmars.transfer.internal.TransferService;
import com.bankofmars.transfer.internal.TransferService.ExecutionResult;
import com.bankofmars.transfer.internal.TransferService.TransferDto;
import com.bankofmars.transfer.internal.TransferService.TransferJourneyDto;
import com.bankofmars.transfer.quote.QuoteService;
import com.bankofmars.transfer.quote.QuoteService.TransferQuoteDto;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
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
    public PageResponse<TransferDto> listTransfers(
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String direction,
            @RequestParam(required = false) String status) {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        int clamped = Math.max(1, Math.min(100, limit));
        return PageResponse.ofLastPage(
                transferService.listVisible(principal.userId(), principal.isStaff(), direction, status, clamped));
    }

    @GetMapping("/transfers/{id}")
    public TransferDto getTransfer(@PathVariable UUID id) {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        TransferDto dto = transferService.findById(id).orElseThrow(() -> DomainException.notFound("Transfer not found"));
        return dto;
    }

    @GetMapping("/transfers/{id}/journey")
    public TransferJourneyDto getJourney(@PathVariable UUID id) {
        ownershipGuard.requireAuthenticated();
        return transferService.getJourneyById(id, false);
    }

    @GetMapping("/track/{shareToken}")
    public TransferJourneyDto trackShared(@PathVariable String shareToken) {
        return transferService.trackByShareToken(shareToken);
    }

    @PostMapping("/transfers/{id}/cancel")
    public TransferDto cancel(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @PathVariable UUID id,
            @Valid @RequestBody ReasonRequest req) {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        return transferService.cancelBeforeDispatch(principal, id, req.reason());
    }

    @PostMapping("/transfers/{id}/reverse")
    public ResponseEntity<Object> reverse(
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @PathVariable UUID id,
            @Valid @RequestBody ReasonRequest req) {
        AuthPrincipal principal = ownershipGuard.requireAnyRole("OPS", "ADMIN");
        Object result = transferService.reverseTransfer(principal, id, req.reason());
        HttpStatus status = result instanceof TransferDto ? HttpStatus.CREATED : HttpStatus.ACCEPTED;
        return ResponseEntity.status(status).body(result);
    }
}
