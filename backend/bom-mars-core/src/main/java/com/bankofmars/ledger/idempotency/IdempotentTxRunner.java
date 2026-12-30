package com.bankofmars.ledger.idempotency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Executes an idempotent write using two distinct transaction boundaries:
 * <ol>
 *   <li>Claims {@code (userId, key)} in its own short {@code REQUIRES_NEW} transaction via {@link IdempotencyService}.</li>
 *   <li>Runs the domain mutation and marks the key {@code COMPLETED} inside ONE single ACID transaction
 *       (at most 1 HikariCP connection per request, preventing pool deadlock under virtual threads).</li>
 * </ol>
 * On any {@link RuntimeException}, releases the {@code IN_PROGRESS} lock so the caller can safely retry.
 */
@Component
public class IdempotentTxRunner {

    public record HttpPayload<T>(int httpStatus, T body) {}

    public record Outcome<T>(boolean replayed, int httpStatus, String bodyJson, T body) {}

    private final IdempotencyService idempotency;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate txTemplate;

    public IdempotentTxRunner(
            IdempotencyService idempotency,
            ObjectMapper objectMapper,
            PlatformTransactionManager txManager) {
        this.idempotency = idempotency;
        this.objectMapper = objectMapper;
        this.txTemplate = new TransactionTemplate(txManager);
    }

    public <T> Outcome<T> execute(
            UUID userId,
            String idempotencyKey,
            String httpMethod,
            String requestPath,
            String requestHash,
            Supplier<HttpPayload<T>> action) {
        var claim = idempotency.claim(userId, idempotencyKey, httpMethod, requestPath, requestHash);
        if (!claim.claimed()) {
            return new Outcome<>(true, claim.replayStatus(), claim.replayBodyJson(), null);
        }
        try {
            return txTemplate.execute(status -> {
                HttpPayload<T> payload = action.get();
                String json = serialize(payload.body());
                idempotency.completeInCurrentTx(userId, idempotencyKey, payload.httpStatus(), json);
                return new Outcome<>(false, payload.httpStatus(), json, payload.body());
            });
        } catch (RuntimeException ex) {
            idempotency.releaseOnFailure(userId, idempotencyKey);
            throw ex;
        }
    }

    private String serialize(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize idempotent response", e);
        }
    }
}
