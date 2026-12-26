package com.bankofmars.outbox;

import com.bankofmars.auth.security.AuthPrincipal;
import com.bankofmars.auth.security.OwnershipGuard;
import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.pagination.PageResponse;
import com.bankofmars.shared.web.TraceContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Domain event outbox (notifications, webhooks, CDC ONLY — never duplicates earth_settlements wire dispatch).
 */
@Service
public class OutboxAndNotificationService {

    public record NotificationDto(
            UUID id,
            UUID transferId,
            String type,
            String deliveryStatus,
            Instant readAt,
            Instant createdAt
    ) {}

    private final JdbcClient jdbc;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public OutboxAndNotificationService(JdbcClient jdbc, ObjectMapper objectMapper, Clock clock) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public UUID enqueueEvent(
            String aggregateType, UUID aggregateId, String type, Map<String, Object> payload, Instant now) {
        UUID id = UUID.randomUUID();
        String json;
        try {
            json = objectMapper.writeValueAsString(payload == null ? Map.of() : payload);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid outbox payload", e);
        }
        jdbc.sql("""
                        INSERT INTO outbox_events (
                            id, aggregate_type, aggregate_id, type, event_version,
                            trace_id, payload, next_retry_at, created_at
                        ) VALUES (
                            :id, :aggType, :aggId, :type, 1,
                            :traceId, CAST(:payload AS jsonb), :now, :now
                        )
                        """)
                .param("id", id)
                .param("aggType", aggregateType)
                .param("aggId", aggregateId)
                .param("type", type)
                .param("traceId", TraceContext.currentTraceId())
                .param("payload", json)
                .param("now", Timestamp.from(now))
                .update();
        return id;
    }

    public void createNotificationIdempotent(
            UUID userId, UUID transferId, String type, String dedupeKey, Map<String, Object> payload, Instant now) {
        String json;
        try {
            json = objectMapper.writeValueAsString(payload == null ? Map.of() : payload);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid notification payload", e);
        }
        jdbc.sql("""
                        INSERT INTO notifications (
                            id, user_id, transfer_id, type, dedupe_key, channel, payload, delivery_status, created_at
                        ) VALUES (
                            :id, :uid, :tid, :type, :dedupe, 'IN_APP', CAST(:payload AS jsonb), 'SENT', :now
                        )
                        ON CONFLICT (user_id, dedupe_key) DO NOTHING
                        """)
                .param("id", UUID.randomUUID())
                .param("uid", userId)
                .param("tid", transferId)
                .param("type", type)
                .param("dedupe", dedupeKey)
                .param("payload", json)
                .param("now", Timestamp.from(now))
                .update();
    }

    public List<NotificationDto> listForUser(UUID userId, int limit) {
        return jdbc.sql("""
                        SELECT id, transfer_id, type, delivery_status, read_at, created_at
                        FROM notifications
                        WHERE user_id = :uid
                        ORDER BY created_at DESC
                        LIMIT :limit
                        """)
                .param("uid", userId)
                .param("limit", limit)
                .query((rs, rowNum) -> {
                    Timestamp read = rs.getTimestamp("read_at");
                    return new NotificationDto(
                            rs.getObject("id", UUID.class),
                            rs.getObject("transfer_id", UUID.class),
                            rs.getString("type"),
                            rs.getString("delivery_status"),
                            read == null ? null : read.toInstant(),
                            rs.getTimestamp("created_at").toInstant());
                })
                .list();
    }

    public void markRead(UUID userId, UUID notificationId) {
        int updated = jdbc.sql("""
                        UPDATE notifications
                        SET read_at = :now
                        WHERE id = :id AND user_id = :uid
                        """)
                .param("now", Timestamp.from(clock.instant()))
                .param("id", notificationId)
                .param("uid", userId)
                .update();
        if (updated == 0) {
            throw DomainException.notFound("Notification not found");
        }
    }

    @RestController
    @RequestMapping("/api/v1/notifications")
    public static class NotificationController {

        private final OutboxAndNotificationService service;
        private final OwnershipGuard ownershipGuard;

        public NotificationController(OutboxAndNotificationService service, OwnershipGuard ownershipGuard) {
            this.service = service;
            this.ownershipGuard = ownershipGuard;
        }

        @GetMapping
        public PageResponse<NotificationDto> list(
                @RequestParam(required = false) String cursor,
                @RequestParam(defaultValue = "50") int limit) {
            AuthPrincipal principal = ownershipGuard.requireAuthenticated();
            int clamped = Math.max(1, Math.min(100, limit));
            return PageResponse.ofLastPage(service.listForUser(principal.userId(), clamped));
        }

        @PostMapping("/{id}/read")
        @ResponseStatus(HttpStatus.NO_CONTENT)
        public void markRead(@PathVariable UUID id) {
            AuthPrincipal principal = ownershipGuard.requireAuthenticated();
            service.markRead(principal.userId(), id);
        }
    }
}
