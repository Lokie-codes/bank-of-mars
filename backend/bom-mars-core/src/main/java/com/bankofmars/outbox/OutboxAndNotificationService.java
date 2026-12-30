package com.bankofmars.outbox;

import com.bankofmars.shared.error.DomainException;
import com.bankofmars.shared.web.TraceContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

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

    public record OutboxEventDto(
            UUID id,
            String aggregateType,
            UUID aggregateId,
            String type,
            int eventVersion,
            String traceId,
            String payloadJson,
            int attempts,
            Instant nextRetryAt,
            String lastError,
            Instant publishedAt,
            Instant createdAt
    ) {}

    public List<OutboxEventDto> listOutboxEvents(Boolean published, String type, int limit) {
        int clamped = Math.max(1, Math.min(200, limit));
        StringBuilder sql = new StringBuilder("""
                SELECT id, aggregate_type, aggregate_id, type, event_version, trace_id,
                       payload::text, attempts, next_retry_at, last_error, published_at, created_at
                FROM outbox_events
                WHERE 1=1
                """);
        if (Boolean.TRUE.equals(published)) {
            sql.append(" AND published_at IS NOT NULL");
        } else if (Boolean.FALSE.equals(published)) {
            sql.append(" AND published_at IS NULL");
        }
        boolean hasType = type != null && !type.isBlank();
        if (hasType) {
            sql.append(" AND type = :type");
        }
        sql.append(" ORDER BY created_at DESC LIMIT :limit");
        var spec = jdbc.sql(sql.toString()).param("limit", clamped);
        if (hasType) {
            spec = spec.param("type", type.trim());
        }
        return spec.query((rs, rowNum) -> {
            Timestamp pub = rs.getTimestamp("published_at");
            return new OutboxEventDto(
                    rs.getObject("id", UUID.class),
                    rs.getString("aggregate_type"),
                    rs.getObject("aggregate_id", UUID.class),
                    rs.getString("type"),
                    rs.getInt("event_version"),
                    rs.getString("trace_id"),
                    rs.getString("payload"),
                    rs.getInt("attempts"),
                    rs.getTimestamp("next_retry_at").toInstant(),
                    rs.getString("last_error"),
                    pub == null ? null : pub.toInstant(),
                    rs.getTimestamp("created_at").toInstant());
        }).list();
    }
}
