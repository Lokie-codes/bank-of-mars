package com.bankofmars.ledger.api;

import com.bankofmars.auth.repo.UserRepository;
import com.bankofmars.auth.security.AuthPrincipal;
import com.bankofmars.auth.security.OwnershipGuard;
import com.bankofmars.ledger.account.AccountRepository;
import com.bankofmars.ledger.account.AccountRepository.AccountRecord;
import com.bankofmars.ledger.account.AccountRepository.FundingInstrumentRecord;
import com.bankofmars.ledger.posting.JournalPoster;
import com.bankofmars.ledger.posting.JournalPoster.LedgerEntryView;
import com.bankofmars.shared.domain.Currency;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.error.ErrorCode;
import com.bankofmars.shared.pagination.CursorCodec;
import com.bankofmars.shared.pagination.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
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
    public PageResponse<AccountDto> listAccounts(
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit) {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        int clamped = Math.max(1, Math.min(100, limit));
        List<AccountDto> items = accountRepo.findByUserId(principal.userId(), clamped).stream()
                .map(AccountController::toDto)
                .toList();
        return PageResponse.ofLastPage(items);
    }

    @PostMapping("/accounts")
    @ResponseStatus(HttpStatus.CREATED)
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
    public AccountDto getAccount(@PathVariable UUID id) {
        AccountRecord acct = accountRepo.findById(id)
                .orElseThrow(() -> DomainException.notFound("Account not found"));
        ownershipGuard.requireOwnerOrRoles(acct.userId(), "AUDITOR", "ADMIN");
        return toDto(acct);
    }

    @GetMapping("/accounts/{id}/ledger")
    public PageResponse<LedgerEntryView> getAccountLedger(
            @PathVariable UUID id,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit) {
        AccountRecord acct = accountRepo.findById(id)
                .orElseThrow(() -> DomainException.notFound("Account not found"));
        ownershipGuard.requireOwnerOrRoles(acct.userId(), "AUDITOR", "ADMIN");
        int clamped = Math.max(1, Math.min(100, limit));
        Long afterSeq = cursor == null || cursor.isBlank() ? null : CursorCodec.decodeSequence(cursor);
        List<LedgerEntryView> fetched = journalPoster.listAccountEntries(id, afterSeq, clamped + 1);
        boolean hasMore = fetched.size() > clamped;
        List<LedgerEntryView> page = hasMore ? fetched.subList(0, clamped) : fetched;
        String nextCursor = hasMore ? CursorCodec.encodeSequence(page.get(page.size() - 1).sequence()) : null;
        return new PageResponse<>(page, nextCursor, hasMore);
    }

    @GetMapping("/funding-instruments")
    public FundingInstrumentListResponse listFundingInstruments() {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        List<FundingInstrumentDto> items = accountRepo.findFundingInstrumentsByUser(principal.userId()).stream()
                .map(AccountController::toDto)
                .toList();
        return new FundingInstrumentListResponse(items);
    }

    @PostMapping("/funding-instruments")
    @ResponseStatus(HttpStatus.CREATED)
    public FundingInstrumentDto createFundingInstrument(@Valid @RequestBody CreateFundingInstrumentRequest req) {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        String hash = sha256(req.externalRefToken());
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

    private static String sha256(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
