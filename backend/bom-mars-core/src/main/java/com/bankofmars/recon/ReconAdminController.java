package com.bankofmars.recon;

import com.bankofmars.audit.AuditLogService;
import com.bankofmars.audit.MakerCheckerService;
import com.bankofmars.audit.MakerCheckerService.ApprovalDto;
import com.bankofmars.auth.security.AuthPrincipal;
import com.bankofmars.auth.security.OwnershipGuard;
import com.bankofmars.recon.ReconciliationService.ReconBreakDto;
import com.bankofmars.recon.ReconciliationService.ReconciliationReportDto;
import com.bankofmars.time.service.TimeAndLinkService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin REST endpoints for reconciliation reports, break resolution, and conjunction calendar edits.
 */
@RestController
@RequestMapping("/api/v1/admin")
@Tag(name = "Admin — Reconciliation", description = "Bilateral gross Mars vs Earth clearing reconciliation and conjunction edits")
public class ReconAdminController {

    public record ProposeConjunctionRequest(
            @NotNull Instant conjunctionAt,
            @NotNull Instant moratoriumStart,
            @NotNull Instant moratoriumEnd,
            @NotBlank @Size(min = 10, max = 500) String reason
    ) {}

    public record ResolveBreakRequest(
            @Pattern(regexp = "^(RESOLVED|WRITTEN_OFF)$") String status,
            @NotBlank @Size(min = 10, max = 500) String reason
    ) {}

    private final ReconciliationService service;
    private final MakerCheckerService makerChecker;
    private final OwnershipGuard ownershipGuard;
    private final TimeAndLinkService timeAndLink;
    private final AuditLogService auditLog;

    public ReconAdminController(
            ReconciliationService service,
            MakerCheckerService makerChecker,
            OwnershipGuard ownershipGuard,
            TimeAndLinkService timeAndLink,
            AuditLogService auditLog) {
        this.service = service;
        this.makerChecker = makerChecker;
        this.ownershipGuard = ownershipGuard;
        this.timeAndLink = timeAndLink;
        this.auditLog = auditLog;
    }

    @GetMapping({"/reconciliation", "/reconciliation/latest"})
    @Operation(summary = "Get latest bilateral reconciliation runs and open breaks")
    public ReconciliationReportDto getLatest() {
        ownershipGuard.requireAnyRole("OPS", "ADMIN", "AUDITOR");
        return service.latestReport();
    }

    @PostMapping("/reconciliation/breaks/{id}/resolve")
    @Operation(summary = "Resolve or write off an open reconciliation break")
    public ReconBreakDto resolveBreak(@PathVariable UUID id, @Valid @RequestBody ResolveBreakRequest req) {
        AuthPrincipal principal = ownershipGuard.requireAnyRole("OPS", "ADMIN");
        String role = principal.hasRole("ADMIN") ? "ADMIN" : "OPS";
        return service.resolveBreak(
                id, req.status() == null ? "RESOLVED" : req.status(), principal.userId(), role, req.reason(), auditLog);
    }

    @PostMapping("/earth-link/conjunction")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Propose a solar conjunction window edit (four-eyes maker-checker)")
    public ApprovalDto proposeConjunctionEdit(@Valid @RequestBody ProposeConjunctionRequest req) {
        AuthPrincipal principal = ownershipGuard.requireAnyRole("OPS", "ADMIN");
        long msd = timeAndLink.assignValueDate(timeAndLink.nowUtc()).msdValueDate();
        return makerChecker.createPending(
                "CONJUNCTION_EDIT", "CONJUNCTION_CALENDAR", req.conjunctionAt().toString(),
                Map.of(
                        "conjunctionAt", req.conjunctionAt().toString(),
                        "moratoriumStart", req.moratoriumStart().toString(),
                        "moratoriumEnd", req.moratoriumEnd().toString()),
                principal.userId(), req.reason(), msd);
    }
}
