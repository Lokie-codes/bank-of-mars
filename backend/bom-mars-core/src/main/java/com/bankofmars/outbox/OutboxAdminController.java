package com.bankofmars.outbox;

import com.bankofmars.auth.security.OwnershipGuard;
import com.bankofmars.outbox.OutboxAndNotificationService.OutboxEventDto;
import com.bankofmars.shared.pagination.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Staff-only inspection endpoint for the domain event outbox.
 */
@RestController
@RequestMapping("/api/v1/admin/outbox")
@Tag(name = "Admin — Outbox", description = "Domain event outbox visibility (notifications, webhooks, CDC)")
public class OutboxAdminController {

    private final OutboxAndNotificationService service;
    private final OwnershipGuard ownershipGuard;

    public OutboxAdminController(OutboxAndNotificationService service, OwnershipGuard ownershipGuard) {
        this.service = service;
        this.ownershipGuard = ownershipGuard;
    }

    @GetMapping
    @Operation(summary = "List domain outbox events")
    public PageResponse<OutboxEventDto> list(
            @RequestParam(required = false) Boolean published,
            @RequestParam(required = false) String type,
            @RequestParam(defaultValue = "50") int limit) {
        ownershipGuard.requireAnyRole("OPS", "ADMIN", "AUDITOR");
        return PageResponse.ofLastPage(service.listOutboxEvents(published, type, limit));
    }
}
