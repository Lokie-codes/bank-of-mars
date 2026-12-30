package com.bankofmars.outbox;

import com.bankofmars.auth.security.AuthPrincipal;
import com.bankofmars.auth.security.OwnershipGuard;
import com.bankofmars.outbox.OutboxAndNotificationService.NotificationDto;
import com.bankofmars.shared.pagination.PageResponse;
import com.bankofmars.shared.web.PaginationSupport;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Customer-facing in-app notification endpoints.
 */
@RestController
@RequestMapping("/api/v1/notifications")
@Tag(name = "Notifications", description = "In-app transfer lifecycle notifications")
public class NotificationController {

    private final OutboxAndNotificationService service;
    private final OwnershipGuard ownershipGuard;

    public NotificationController(OutboxAndNotificationService service, OwnershipGuard ownershipGuard) {
        this.service = service;
        this.ownershipGuard = ownershipGuard;
    }

    @GetMapping
    @Operation(summary = "List caller notifications")
    public PageResponse<NotificationDto> list(
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int limit) {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        int clamped = PaginationSupport.clampLimit(limit, 100);
        return PageResponse.ofLastPage(service.listForUser(principal.userId(), clamped));
    }

    @PostMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Mark a notification as read")
    public void markRead(@PathVariable UUID id) {
        AuthPrincipal principal = ownershipGuard.requireAuthenticated();
        service.markRead(principal.userId(), id);
    }
}
