package com.bankofmars.audit;

import com.bankofmars.audit.MakerCheckerService.ApprovalDto;
import com.bankofmars.auth.security.AuthPrincipal;
import com.bankofmars.auth.security.OwnershipGuard;
import com.bankofmars.shared.pagination.PageResponse;
import com.bankofmars.time.service.TimeAndLinkService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for listing and deciding four-eyes maker-checker approvals.
 */
@RestController
@RequestMapping("/api/v1/admin/approvals")
@Tag(name = "Admin — Approvals", description = "Four-eyes maker-checker approval queue (checker_id != maker_id)")
public class ApprovalController {

    public record DecideApprovalRequest(
            @NotBlank @Pattern(regexp = "^(APPROVE|REJECT)$") String decision,
            @NotBlank @Size(min = 10, max = 500) String reason
    ) {}

    private final MakerCheckerService service;
    private final OwnershipGuard ownershipGuard;
    private final TimeAndLinkService timeAndLink;

    public ApprovalController(
            MakerCheckerService service,
            OwnershipGuard ownershipGuard,
            TimeAndLinkService timeAndLink) {
        this.service = service;
        this.ownershipGuard = ownershipGuard;
        this.timeAndLink = timeAndLink;
    }

    @GetMapping
    @Operation(summary = "List maker-checker approvals")
    public PageResponse<ApprovalDto> listApprovals(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String actionType,
            @RequestParam(defaultValue = "50") int limit) {
        ownershipGuard.requireAnyRole("OPS", "ADMIN", "AUDITOR");
        return PageResponse.ofLastPage(service.listApprovals(status, actionType, limit));
    }

    @PostMapping({"/{id}/decide", "/{id}/decision"})
    @Operation(summary = "Approve or reject a pending maker-checker request")
    public ApprovalDto decideApproval(@PathVariable UUID id, @Valid @RequestBody DecideApprovalRequest req) {
        AuthPrincipal principal = ownershipGuard.requireAnyRole("OPS", "ADMIN");
        long msd = timeAndLink.assignValueDate(timeAndLink.nowUtc()).msdValueDate();
        return service.decide(id, principal.userId(), req.decision(), req.reason(), msd);
    }
}
