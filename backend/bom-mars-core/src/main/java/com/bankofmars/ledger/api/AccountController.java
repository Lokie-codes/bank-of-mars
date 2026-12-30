package com.bankofmars.ledger.api;

import com.bankofmars.auth.repo.UserRepository;
import com.bankofmars.auth.security.AuthPrincipal;
import com.bankofmars.auth.security.OwnershipGuard;
import com.bankofmars.ledger.account.AccountRepository;
import com.bankofmars.ledger.account.AccountRepository.AccountRecord;
import com.bankofmars.ledger.account.AccountRepository.FundingInstrumentRecord;
import com.bankofmars.ledger.posting.JournalPoster;
import com.bankofmars.ledger.posting.JournalPoster.LedgerEntryView;
import com.bankofmars.shared.crypto.HashUtils;
import com.bankofmars.shared.domain.Currency;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import com.bankofmars.shared.pagination.CursorCodec;
import com.bankofmars.shared.pagination.CursorCodec.CompositeCursor;
import com.bankofmars.shared.pagination.PageResponse;
import com.bankofmars.shared.web.PaginationSupport;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Accounts", description = "Customer MRS accounts, sequence-ordered ledgers, and Earth funding instruments")
public class AccountController {

    public record AccountDto(
            UUID id,
            String accountNumber,
            String type,
            String accountClass,
            String normalSide,
            String currency,
            String status,
            long balanceMinor
    ) {}

    public record OpenAccountRequest(
            @NotBlank @Pattern(regexp = "^(CHECKING|SAVINGS)$") String type
    ) {}

    public record FundingInstrumentDto(
            UUID id,
            String kind,
            String maskedDisplay,
            String currency,
            String status
    ) {}

    public record CreateFundingInstrumentRequest(
            @NotBlank @Pattern(regexp = "^(BANK_ACCOUNT|CARD_TOKEN|PAYROLL_SOURCE)$") String kind,
            @NotBlank @Size(min = 8, max = 128) String externalRefToken,
            @NotBlank @Pattern(regexp = "^(USD|GBP)$") String currency
    ) {}

    public record FundingInstrumentListResponse(List<FundingInstrumentDto> items) {}

    private final AccountRepository accountRepo;
    private final UserRepository userRepo;
    private final JournalPoster journalPoster;
    private final OwnershipGuard ownershipGuard;
    private final Clock clock;

    public AccountController(
            AccountRepository accountRepo,
            UserRepository userRepo,
            JournalPoster journalPoster,
            OwnershipGuard ownershipGuard,
            Clock clock) {
        this.accountRepo = accountRepo;
        this.userRepo = userRepo;
        this.journalPoster = journalPoster;
        this.ownershipGuard = ownershipGuard;
        this.clock = clock;
    }

    @GetMapping("/accounts")
    @Operation(summary = "List caller accounts", description = "Keyset-paginated list of MRS accounts owned by the authenticated user.")
    public PageResponse<AccountDto> listAccounts(
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit) {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        int clamped = PaginationSupport.clampLimit(limit, 100);
        CompositeCursor decoded = PaginationSupport.decodeCompositeOrBadRequest(cursor);
        List<AccountRecord> fetched = accountRepo.findByUserId(
                principal.userId(),
                decoded == null ? null : decoded.timestamp(),
                decoded == null ? null : decoded.id(),
                clamped + 1);
        PageResponse<AccountRecord> rawPage = PaginationSupport.slicePage(
                fetched, clamped, r -> CursorCodec.encodeComposite(r.createdAt(), r.id()));
        return new PageResponse<>(
                rawPage.items().stream().map(AccountController::toDto).toList(),
                rawPage.nextCursor(),
                rawPage.hasMore());
    }

    @PostMapping("/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Open a new MRS account", description = "Requires ACTIVE KYC status.")
    @ApiResponse(responseCode = "201", description = "Account opened")
    @ApiResponse(responseCode = "403", description = "ACTIVE KYC status required")
    public AccountDto openAccount(@Valid @RequestBody OpenAccountRequest req) {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        var user = userRepo.findById(principal.userId())
                .orElseThrow(() -> DomainException.notFound("User not found"));
        if (!"ACTIVE".equals(user.status())) {
            throw new DomainException(ErrorCode.KYC_REQUIRED, "ACTIVE KYC status required to open an account");
        }
        String colony = user.colonyCode() != null ? user.colonyCode() : "ERTH";
        UUID id = UUID.randomUUID();
        String acctNum = "MRS-" + colony + "-0001-" + id.toString().substring(0, 8).toUpperCase();
        AccountRecord created = accountRepo.insertCustomerAccount(
                id, principal.userId(), acctNum, req.type(), Currency.MRS, clock.instant());
        return toDto(created);
    }

    @GetMapping("/accounts/{id}")
    @Operation(summary = "Get account details", description = "Accessible to account owner, AUDITOR, or ADMIN.")
    public AccountDto getAccount(@PathVariable UUID id) {
        AccountRecord acct = accountRepo.findById(id)
                .orElseThrow(() -> DomainException.notFound("Account not found"));
        ownershipGuard.requireOwnerOrRoles(acct.userId(), "AUDITOR", "ADMIN");
        return toDto(acct);
    }

    @GetMapping("/accounts/{id}/ledger")
    @Operation(summary = "Get immutable account ledger entries", description = "Strictly ordered by monotonic sequence (never timestamps).")
    public PageResponse<LedgerEntryView> getAccountLedger(
            @PathVariable UUID id,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit) {
        AccountRecord acct = accountRepo.findById(id)
                .orElseThrow(() -> DomainException.notFound("Account not found"));
        ownershipGuard.requireOwnerOrRoles(acct.userId(), "AUDITOR", "ADMIN");
        int clamped = PaginationSupport.clampLimit(limit, 100);
        Long afterSeq = PaginationSupport.decodeSequenceOrBadRequest(cursor);
        List<LedgerEntryView> fetched = journalPoster.listAccountEntries(id, afterSeq, clamped + 1);
        return PaginationSupport.slicePage(fetched, clamped, e -> CursorCodec.encodeSequence(e.sequence()));
    }

    @GetMapping("/funding-instruments")
    @Operation(summary = "List linked Earth funding instruments")
    public FundingInstrumentListResponse listFundingInstruments() {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        List<FundingInstrumentDto> items = accountRepo.findFundingInstrumentsByUser(principal.userId()).stream()
                .map(AccountController::toDto)
                .toList();
        return new FundingInstrumentListResponse(items);
    }

    @PostMapping("/funding-instruments")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Link an Earth USD/GBP funding instrument", description = "Stores only a SHA-256 hash and masked tail — never raw bank details.")
    public FundingInstrumentDto createFundingInstrument(@Valid @RequestBody CreateFundingInstrumentRequest req) {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        String hash = HashUtils.sha256Hex(req.externalRefToken());
        String tail = req.externalRefToken().length() >= 4
                ? req.externalRefToken().substring(req.externalRefToken().length() - 4)
                : req.externalRefToken();
        String masked = req.currency() + "-****-" + tail;
        FundingInstrumentRecord created = accountRepo.insertFundingInstrument(
                UUID.randomUUID(),
                principal.userId(),
                req.kind(),
                hash,
                masked,
                Currency.valueOf(req.currency()),
                clock.instant());
        return toDto(created);
    }

    private static AccountDto toDto(AccountRecord a) {
        return new AccountDto(
                a.id(), a.accountNumber(), a.type(), a.accountClass(),
                a.normalSide().name(), a.currency().name(), a.status(), a.balanceMinor());
    }

    private static FundingInstrumentDto toDto(FundingInstrumentRecord f) {
        return new FundingInstrumentDto(f.id(), f.kind(), f.maskedDisplay(), f.currency().name(), f.status());
    }
}
