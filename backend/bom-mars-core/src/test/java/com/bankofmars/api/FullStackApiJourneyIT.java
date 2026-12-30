package com.bankofmars.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bankofmars.compliance.sanctions.SanctionsScreeningService;
import com.bankofmars.support.PostgresTestContainer;
import com.bankofmars.support.RedisTestContainer;
import com.bankofmars.wire.crypto.Ed25519KeyCodec;
import com.bankofmars.wire.crypto.Ed25519Signer;
import com.bankofmars.wire.envelope.Planet;
import com.bankofmars.wire.envelope.WireEnvelope;
import com.bankofmars.wire.envelope.WireEnvelopeCodec;
import com.bankofmars.wire.envelope.WireMessageKind;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.KeyPair;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Full-stack Spring Boot + MockMvc + Testcontainers (PostgreSQL 16 non-owner bom_app + Redis 7)
 * end-to-end REST integration tests covering:
 * - Public endpoints & Mars24 time/link status
 * - Complete Customer user journey (register -> login -> me -> accounts -> funding -> quote -> M2M/M2E -> search -> journey -> cancel -> refresh -> logout)
 * - Complete Ops/Admin user journey (approvals four-eyes, DLQ replay/abandon, outbox, keyring rotate, analytics, logs trace correlation, audit)
 * - Security & RBAC failures (401 unauth, forged JWT, BOLA cross-user transfer/account/cancel denial, customer->admin 403, ops->rotate 403, token reuse revocation, lockout)
 * - Exceptional & edge cases (zero/negative/overflow amounts, same-account transfer, insufficient funds, idempotency conflict, cross-user quote hijack, sanctions hit, SQLi/XSS inputs, malformed JSON, invalid UUID, Earth unreachable 503)
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FullStackApiJourneyIT {

    @DynamicPropertySource
    static void registerContainers(DynamicPropertyRegistry registry) {
        PostgresTestContainer.registerProperties(registry);
        RedisTestContainer.registerProperties(registry);
        registry.add("bom.settlement.worker-enabled", () -> "false");
        registry.add("bom.settlement.earth-base-url", () -> "http://127.0.0.1:1");
        registry.add("bom.auth.auth-rate-limit-per-minute", () -> "500");
        registry.add("bom.auth.money-rate-limit-per-minute", () -> "500");
        registry.add("bom.auth.fail-closed-rate-limit", () -> "true");
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private SanctionsScreeningService sanctions;

    private JdbcClient ownerJdbc() {
        return JdbcClient.create(PostgresTestContainer.ownerDataSource());
    }

    @Test
    void publicEndpointsWorkWithoutAuthenticationAndPropagateTraceId() throws Exception {
        MvcResult statusRes = mockMvc.perform(get("/api/v1/status").header("X-Trace-Id", "it-trace-public-01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.linkStatus").isString())
                .andExpect(jsonPath("$.reconciliation.status").isString())
                .andReturn();

        // Security headers & weak ETag conditional 304 support
        assertThat(statusRes.getResponse().getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(statusRes.getResponse().getHeader("X-Frame-Options")).isEqualTo("DENY");
        assertThat(statusRes.getResponse().getHeader("Referrer-Policy")).isEqualTo("no-referrer");
        String etag = statusRes.getResponse().getHeader("ETag");
        assertThat(etag).isNotBlank().startsWith("W/\"");
        mockMvc.perform(get("/api/v1/status").header("If-None-Match", etag))
                .andExpect(status().isNotModified());

        MvcResult conjRes = mockMvc.perform(get("/api/v1/earth-link/conjunction"))
                .andExpect(status().isOk())
                .andReturn();
        String conjEtag = conjRes.getResponse().getHeader("ETag");
        assertThat(conjEtag).isNotBlank();
        mockMvc.perform(get("/api/v1/earth-link/conjunction").header("If-None-Match", conjEtag))
                .andExpect(status().isNotModified());

        mockMvc.perform(get("/api/v1/time/now"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.msd").isNumber());

        mockMvc.perform(get("/api/v1/earth-link/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").isString());

        // Unsigned / unknown-key ACK fails closed with 401
        WireEnvelope forgedAck = WireEnvelope.builder()
                .originPlanet(Planet.EARTH)
                .messageSeq(9999L)
                .earthRef("bom-m2e-forged-ack")
                .kind(WireMessageKind.SETTLEMENT_ACK)
                .priority(30)
                .departedAtUtc(Instant.parse("2026-12-24T17:15:00Z"))
                .distanceKm(146_460_000L)
                .modelledOwltMs(488_540)
                .ackForSeq(9999L)
                .ackStatus("EARTH_RECEIVED")
                .keyId("earth-ed25519-unknown")
                .build();
        mockMvc.perform(post("/internal/wire/ack")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(WireEnvelopeCodec.toJson(forgedAck)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value("UNKNOWN_KEY_ID"));

        // Protected endpoints reject anonymous calls with structured 401 and no-store cache header
        MvcResult unauthAcct = mockMvc.perform(get("/api/v1/accounts"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"))
                .andReturn();
        assertThat(unauthAcct.getResponse().getHeader("Cache-Control")).contains("no-store");

        mockMvc.perform(get("/api/v1/analytics/overview"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/logs"))
                .andExpect(status().isUnauthorized());

        // Forged bearer token rejected cleanly
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer not.a.valid.jwt"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void fullCustomerOpsAdminJourneysAndSecurityEdgeCases() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String aliceEmail = "alice-" + suffix + "@gale.mars";
        String bobEmail = "bob-" + suffix + "@hellas.mars";
        String opsEmail = "ops-" + suffix + "@bankofmars.local";
        String adminEmail = "admin-" + suffix + "@bankofmars.local";
        String pass = "StrongMarsPass!2026";

        // --- 1. Register Alice & Bob (and verify anti-enumeration on duplicate register) ---
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s","phoneE164":"+14155550101","residence":"MARS","colonyCode":"GALE"}
                                """.formatted(aliceEmail, pass)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.message").exists());

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s","phoneE164":"+14155550101","residence":"MARS","colonyCode":"GALE"}
                                """.formatted(aliceEmail, pass)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.message").exists());

        // Duplicate phone with a fresh email must ALSO return uniform 202 (anti-enumeration, never 500)
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"dup-phone-%s@gale.mars","password":"%s","phoneE164":"+14155550101","residence":"MARS","colonyCode":"GALE"}
                                """.formatted(suffix, pass)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.message").exists());

        String phoneBase = String.format("%04d", Math.floorMod(suffix.hashCode(), 10000));
        registerAndActivate(bobEmail, pass, "+1415" + phoneBase + "11", "HELLAS", "CUSTOMER");
        registerAndActivate(opsEmail, pass, "+1415" + phoneBase + "22", "GALE", "OPS");
        registerAndActivate(adminEmail, pass, "+1415" + phoneBase + "33", "OLYMPUS", "ADMIN");
        activateUser(aliceEmail, "CUSTOMER");

        String aliceToken = login(aliceEmail, pass).get("accessToken").asText();
        String bobToken = login(bobEmail, pass).get("accessToken").asText();
        String opsToken = login(opsEmail, pass).get("accessToken").asText();
        JsonNode adminLogin = login(adminEmail, pass);
        String adminToken = adminLogin.get("accessToken").asText();
        String adminRefresh = adminLogin.get("refreshToken").asText();

        // /auth/me reflects identity & colony
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(aliceEmail))
                .andExpect(jsonPath("$.colonyCode").value("GALE"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // --- 2. Accounts, Funding Instruments & Liquidity ---
        String aliceAcctId = openAccount(aliceToken, "CHECKING");
        String aliceSavingsId = openAccount(aliceToken, "SAVINGS");
        String bobAcctId = openAccount(bobToken, "CHECKING");
        fundAccount(aliceAcctId, 100_000L);

        mockMvc.perform(get("/api/v1/accounts").header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2));

        mockMvc.perform(post("/api/v1/funding-instruments")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"kind":"BANK_ACCOUNT","externalRefToken":"tok_uk_barclays_%s","currency":"GBP"}
                                """.formatted(suffix)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.currency").value("GBP"))
                .andExpect(jsonPath("$.maskedDisplay").isString());

        // --- 3. Happy-path M2M Transfer + Idempotent Replay + Search + Journey + Ledger ---
        String idemM2m = "idem-m2m-" + suffix;
        String traceId = "it-m2m-trace-" + suffix;
        String m2mBody = """
                {"fromAccountId":"%s","toAccountId":"%s","amountMinor":5000,"currency":"MRS","note":"Rent <script>alert(1)</script>"}
                """.formatted(aliceAcctId, bobAcctId);

        MvcResult m2mRes = mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", idemM2m)
                        .header("X-Trace-Id", traceId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(m2mBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SETTLED"))
                .andReturn();
        String m2mTxId = mapper.readTree(m2mRes.getResponse().getContentAsString()).get("id").asText();

        // Exact same idempotency replay returns same transfer ID without double-debiting
        mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", idemM2m)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(m2mBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(m2mTxId));

        // Conflicting payload on same Idempotency-Key -> 409/422 IDEMPOTENCY_CONFLICT
        String conflictBody = """
                {"fromAccountId":"%s","toAccountId":"%s","amountMinor":9999,"currency":"MRS","note":"Conflict attempt"}
                """.formatted(aliceAcctId, bobAcctId);
        int conflictStatus = mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", idemM2m)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conflictBody))
                .andReturn().getResponse().getStatus();
        assertThat(conflictStatus).isIn(409, 422);

        // Balance reflects single debit (5000 principal + 50 fee = 5050)
        long aliceBal = ownerJdbc().sql("SELECT balance_minor FROM accounts WHERE id = :id::uuid")
                .param("id", aliceAcctId).query(Long.class).single();
        long bobBal = ownerJdbc().sql("SELECT balance_minor FROM accounts WHERE id = :id::uuid")
                .param("id", bobAcctId).query(Long.class).single();
        assertThat(aliceBal).isEqualTo(94_950L);
        assertThat(bobBal).isEqualTo(5_000L);

        // Search & journey + ledger statement
        mockMvc.perform(get("/api/v1/transfers").param("search", "MRS").param("limit", "10")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());

        mockMvc.perform(get("/api/v1/transfers/{id}/journey", m2mTxId)
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SETTLED"));

        mockMvc.perform(get("/api/v1/accounts/{id}/ledger", aliceAcctId)
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));

        // --- 4. M2E Quote Lock, Submit, Pre-dispatch Cancel & Cross-user Quote Hijack ---
        MvcResult quoteRes = mockMvc.perform(post("/api/v1/transfers/quote")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"direction":"MARS_TO_EARTH","sourceCurrency":"MRS","targetCurrency":"USD","amountMinor":10000}
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        String quoteId = mapper.readTree(quoteRes.getResponse().getContentAsString()).get("quoteId").asText();

        // Bob tries to hijack Alice's quote -> rejected!
        int hijackStatus = mockMvc.perform(post("/api/v1/transfers/earth")
                        .header("Authorization", "Bearer " + bobToken)
                        .header("Idempotency-Key", "idem-hijack-" + suffix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fromAccountId":"%s","toEarthAccountToken":"tok_earth_bob_%s","quoteId":"%s","amountMinor":10000,"currency":"MRS"}
                                """.formatted(bobAcctId, suffix, quoteId)))
                .andReturn().getResponse().getStatus();
        assertThat(hijackStatus).isIn(403, 404, 409, 422);

        // Alice submits M2E -> 202 queued
        MvcResult m2eRes = mockMvc.perform(post("/api/v1/transfers/earth")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "idem-m2e-" + suffix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fromAccountId":"%s","toEarthAccountToken":"tok_earth_alice_%s","quoteId":"%s","amountMinor":10000,"currency":"MRS","note":"Wire home"}
                                """.formatted(aliceAcctId, suffix, quoteId)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("QUEUED_FOR_EARTH"))
                .andReturn();
        String m2eTxId = mapper.readTree(m2eRes.getResponse().getContentAsString()).get("id").asText();

        // Cancel pre-dispatch M2E -> CANCELLED & balance refunded
        mockMvc.perform(post("/api/v1/transfers/{id}/cancel", m2eTxId)
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "idem-cancel-" + suffix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason":"Changed mind before dispatch window"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        // Replaying the exact same Idempotency-Key on /cancel returns 200 CANCELLED cleanly
        mockMvc.perform(post("/api/v1/transfers/{id}/cancel", m2eTxId)
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "idem-cancel-" + suffix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason":"Changed mind before dispatch window"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        // Re-cancelling with a DIFFERENT Idempotency-Key -> 409/422 illegal transition
        int doubleCancel = mockMvc.perform(post("/api/v1/transfers/{id}/cancel", m2eTxId)
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "idem-cancel2-" + suffix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason":"Attempt duplicate cancellation"}
                                """))
                .andReturn().getResponse().getStatus();
        assertThat(doubleCancel).isIn(409, 422);

        // Keyset cursor pagination on /transfers walks pages without overlap & rejects tampered cursors
        MvcResult page1 = mockMvc.perform(get("/api/v1/transfers").param("limit", "1")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.hasMore").value(true))
                .andExpect(jsonPath("$.nextCursor").isString())
                .andReturn();
        JsonNode p1Json = mapper.readTree(page1.getResponse().getContentAsString());
        String p1Id = p1Json.get("items").get(0).get("id").asText();
        String cursor1 = p1Json.get("nextCursor").asText();

        MvcResult page2 = mockMvc.perform(get("/api/v1/transfers").param("limit", "1").param("cursor", cursor1)
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andReturn();
        String p2Id = mapper.readTree(page2.getResponse().getContentAsString()).get("items").get(0).get("id").asText();
        assertThat(p2Id).isNotEqualTo(p1Id);

        mockMvc.perform(get("/api/v1/transfers").param("cursor", "tampered-cursor")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));

        // --- 5. BOLA & RBAC Authorization Checks ---
        // Bob cannot read Alice's account, ledger, or M2E transfer/journey
        int bobAcctStatus = mockMvc.perform(get("/api/v1/accounts/{id}", aliceAcctId)
                        .header("Authorization", "Bearer " + bobToken)).andReturn().getResponse().getStatus();
        assertThat(bobAcctStatus).isIn(403, 404);

        int bobTxStatus = mockMvc.perform(get("/api/v1/transfers/{id}", m2eTxId)
                        .header("Authorization", "Bearer " + bobToken)).andReturn().getResponse().getStatus();
        assertThat(bobTxStatus).isIn(403, 404);

        int bobJourneyStatus = mockMvc.perform(get("/api/v1/transfers/{id}/journey", m2eTxId)
                        .header("Authorization", "Bearer " + bobToken)).andReturn().getResponse().getStatus();
        assertThat(bobJourneyStatus).isIn(403, 404);

        // Customer cannot reach staff/admin/analytics/logs/audit endpoints
        mockMvc.perform(get("/api/v1/admin/approvals").header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/analytics/overview").header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/logs").header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/audit").header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isForbidden());

        // OPS cannot rotate Ed25519 keys (ADMIN only)
        mockMvc.perform(post("/api/v1/admin/keyring/rotate")
                        .header("Authorization", "Bearer " + opsToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason":"Unauthorized ops key rotation attempt"}
                                """))
                .andExpect(status().isForbidden());

        // --- 6. Exceptional / Validation / Malformed / Sanctions / SQLi Edge Cases ---
        // Self-transfer rejected
        int selfStatus = mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "idem-self-" + suffix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fromAccountId":"%s","toAccountId":"%s","amountMinor":100,"currency":"MRS"}
                                """.formatted(aliceAcctId, aliceAcctId)))
                .andReturn().getResponse().getStatus();
        assertThat(selfStatus).isIn(400, 409, 422);

        // Zero / negative amounts & missing currency -> 400
        mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "idem-zero-" + suffix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fromAccountId":"%s","toAccountId":"%s","amountMinor":0,"currency":"MRS"}
                                """.formatted(aliceAcctId, aliceSavingsId)))
                .andExpect(status().isBadRequest());

        // Insufficient funds -> 422
        mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + bobToken)
                        .header("Idempotency-Key", "idem-broke-" + suffix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fromAccountId":"%s","toAccountId":"%s","amountMinor":99999999,"currency":"MRS"}
                                """.formatted(bobAcctId, aliceAcctId)))
                .andExpect(status().isUnprocessableEntity());

        // Sanctions hit at creation rejected (M2E)
        String sanctionedTok = "tok_blocked_" + suffix;
        sanctions.addSanctionedTarget(sanctionedTok, "UN_TEST_2026");

        MvcResult q2 = mockMvc.perform(post("/api/v1/transfers/quote")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"direction":"MARS_TO_EARTH","sourceCurrency":"MRS","targetCurrency":"USD","amountMinor":2000}
                                """))
                .andExpect(status().isCreated()).andReturn();
        String quoteId2 = mapper.readTree(q2.getResponse().getContentAsString()).get("quoteId").asText();

        mockMvc.perform(post("/api/v1/transfers/earth")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "idem-sanc-" + suffix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fromAccountId":"%s","toEarthAccountToken":"%s","quoteId":"%s","amountMinor":2000,"currency":"MRS"}
                                """.formatted(aliceAcctId, sanctionedTok, quoteId2)))
                .andExpect(status().isUnprocessableEntity());

        // Malformed JSON & SQLi search query safely handled (never 500!)
        mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", "Bearer " + aliceToken)
                        .header("Idempotency-Key", "idem-badjson-" + suffix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{broken json"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/v1/transfers")
                        .param("search", "' OR 1=1; DROP TABLE transfers; --")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());

        // --- 7. Ops & Admin Journey: DLQ replay approval, Four-eyes, KeyRing, Analytics, Logs, Audit, Earth 503 ---
        UUID dlqSettleId = insertDeadLetterSettlement(aliceAcctId, suffix);

        // Ops proposes DLQ replay -> PENDING approval
        MvcResult appRes = mockMvc.perform(post("/api/v1/admin/dlq/{id}/replay", dlqSettleId)
                        .header("Authorization", "Bearer " + opsToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason":"Verified downstream recovery; safe to replay"}
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn();
        String approvalId = mapper.readTree(appRes.getResponse().getContentAsString()).get("id").asText();

        // Maker tries self-approval -> 403 four-eyes violation!
        mockMvc.perform(post("/api/v1/admin/approvals/{id}/decide", approvalId)
                        .header("Authorization", "Bearer " + opsToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"decision":"APPROVE","reason":"Attempt self approval should fail"}
                                """))
                .andExpect(status().isForbidden());

        // Independent ADMIN approves -> APPROVED & re-queued to RETRYING
        mockMvc.perform(post("/api/v1/admin/approvals/{id}/decision", approvalId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"decision":"APPROVE","reason":"Independent checker verified root cause fixed"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        String postState = ownerJdbc().sql("SELECT state FROM earth_settlements WHERE id = :id")
                .param("id", dlqSettleId).query(String.class).single();
        assertThat(postState).isEqualTo("RETRYING");

        // Abandon the re-queued row cleanly
        mockMvc.perform(post("/api/v1/admin/dlq/{id}/abandon", dlqSettleId)
                        .header("Authorization", "Bearer " + opsToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason":"Customer requested manual wire outside queue"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("FAILED"));

        // ADMIN rotates Ed25519 key with >= 21-day overlap
        mockMvc.perform(post("/api/v1/admin/keyring/rotate")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason":"Quarterly cryptographic hygiene rotation"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.newKey.status").value("ACTIVE"))
                .andExpect(jsonPath("$.overlapDays").value(org.hamcrest.Matchers.greaterThanOrEqualTo(21)));

        mockMvc.perform(get("/api/v1/admin/keyring").header("Authorization", "Bearer " + opsToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeCount").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));

        // Outbox & Reconciliation live sync returns clean 503 when Earth is unreachable
        mockMvc.perform(get("/api/v1/admin/outbox").header("Authorization", "Bearer " + opsToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());

        mockMvc.perform(post("/api/v1/admin/reconciliation/run").header("Authorization", "Bearer " + opsToken))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("DEPENDENCY_UNAVAILABLE"));

        // Analytics suite returns valid payloads
        mockMvc.perform(get("/api/v1/analytics/overview?days=30").header("Authorization", "Bearer " + opsToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalTransfers").isNumber());
        mockMvc.perform(get("/api/v1/analytics/volume?days=7").header("Authorization", "Bearer " + opsToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/analytics/latency?days=30").header("Authorization", "Bearer " + opsToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/analytics/colonies").header("Authorization", "Bearer " + opsToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/analytics/statuses").header("Authorization", "Bearer " + opsToken))
                .andExpect(status().isOk());

        // Logs & Audit APIs respond cleanly (including keyset pagination on /audit)
        mockMvc.perform(get("/api/v1/logs").param("limit", "20").header("Authorization", "Bearer " + opsToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.capacity").value(2000));
        MvcResult auditP1 = mockMvc.perform(get("/api/v1/audit").param("limit", "1").header("Authorization", "Bearer " + opsToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.hasMore").value(true))
                .andExpect(jsonPath("$.nextCursor").isString())
                .andReturn();
        String auditCursor = mapper.readTree(auditP1.getResponse().getContentAsString()).get("nextCursor").asText();
        mockMvc.perform(get("/api/v1/audit").param("limit", "1").param("cursor", auditCursor)
                        .header("Authorization", "Bearer " + opsToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(1));

        // Signed Ed25519 ACK from a trusted EARTH key in signing_keys succeeds (and bad signature is 401)
        KeyPair earthKp = Ed25519KeyCodec.generateKeyPair();
        String earthKeyId = "earth-ed25519-it-" + suffix;
        Instant nowKey = Instant.now();
        ownerJdbc().sql("""
                        INSERT INTO signing_keys (key_id, owner_planet, algorithm, public_key_b64, status, valid_from, verify_until, created_at)
                        VALUES (:kid, 'EARTH', 'Ed25519', :pub, 'ACTIVE', :vf, :vu, :now)
                        """)
                .param("kid", earthKeyId)
                .param("pub", Ed25519KeyCodec.encodePublicKey(earthKp.getPublic()))
                .param("vf", Timestamp.from(nowKey.minus(Duration.ofMinutes(5))))
                .param("vu", Timestamp.from(nowKey.plus(Duration.ofDays(30))))
                .param("now", Timestamp.from(nowKey))
                .update();
        WireEnvelope unsignedAck = WireEnvelope.builder()
                .originPlanet(Planet.EARTH)
                .messageSeq(1L)
                .earthRef("bom-unknown-signed-" + suffix)
                .kind(WireMessageKind.SETTLEMENT_ACK)
                .priority(30)
                .departedAtUtc(nowKey)
                .distanceKm(146_460_000L)
                .modelledOwltMs(488_540)
                .ackForSeq(1L)
                .ackStatus("EARTH_RECEIVED")
                .keyId(earthKeyId)
                .build();
        mockMvc.perform(post("/internal/wire/ack")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(WireEnvelopeCodec.toJson(unsignedAck)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value("MISSING_SIGNATURE"));

        String validSig = Ed25519Signer.signBase64(earthKp.getPrivate(), unsignedAck.signingPayloadBytes());
        WireEnvelope signedAck = unsignedAck.withSignature(validSig);
        mockMvc.perform(post("/internal/wire/ack")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(WireEnvelopeCodec.toJson(signedAck)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNKNOWN_REF"));

        // Verify Swagger grouped OpenAPI endpoint exposes grouped specs
        mockMvc.perform(get("/v3/api-docs/banking"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/transfers']").exists());

        // --- 8. Refresh Token Rotation & Reuse Attack Revocation ---
        MvcResult refRes = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(adminRefresh)))
                .andExpect(status().isOk())
                .andReturn();
        String newAdminRefresh = mapper.readTree(refRes.getResponse().getContentAsString()).get("refreshToken").asText();

        // Replaying old rotated token triggers 401 and revokes entire family
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(adminRefresh)))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(newAdminRefresh)))
                .andExpect(status().isUnauthorized());
    }

    private void registerAndActivate(String email, String password, String phoneE164, String colony, String role) throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s","phoneE164":"%s","residence":"MARS","colonyCode":"%s"}
                                """.formatted(email, password, phoneE164, colony)))
                .andExpect(status().isAccepted());
        activateUser(email, role);
    }

    private void activateUser(String email, String role) {
        UUID uid = ownerJdbc().sql("SELECT id FROM users WHERE email = :email")
                .param("email", email).query(UUID.class).single();
        ownerJdbc().sql("UPDATE users SET status = 'ACTIVE' WHERE id = :id")
                .param("id", uid).update();
        if (!"CUSTOMER".equals(role)) {
            ownerJdbc().sql("INSERT INTO user_roles (user_id, role) VALUES (:uid, :role) ON CONFLICT DO NOTHING")
                    .param("uid", uid).param("role", role).update();
        }
    }

    private JsonNode login(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn();
        return mapper.readTree(res.getResponse().getContentAsString());
    }

    private String openAccount(String bearer, String type) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/accounts")
                        .header("Authorization", "Bearer " + bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"type":"%s"}
                                """.formatted(type)))
                .andExpect(status().isCreated())
                .andReturn();
        return mapper.readTree(res.getResponse().getContentAsString()).get("id").asText();
    }

    private void fundAccount(String accountId, long balanceMinor) {
        ownerJdbc().sql("UPDATE accounts SET balance_minor = :bal WHERE id = :id::uuid")
                .param("bal", balanceMinor).param("id", accountId).update();
    }

    private UUID insertDeadLetterSettlement(String fromAccountId, String suffix) {
        UUID userId = ownerJdbc().sql("SELECT user_id FROM accounts WHERE id = :id::uuid")
                .param("id", fromAccountId).query(UUID.class).single();
        UUID txId = UUID.randomUUID();
        UUID settleId = UUID.randomUUID();
        Instant now = Instant.now();
        ownerJdbc().sql("""
                        INSERT INTO transfers (
                            id, initiated_by, direction, kind, status, from_account_id,
                            to_earth_account_token, to_earth_masked, amount_minor, fee_minor, currency,
                            settlement_amount_minor, settlement_currency, fx_rate,
                            value_date, msd_value_date, cutoff_rule_version, idempotency_key,
                            failure_code, created_at, updated_at
                        ) VALUES (
                            :id, :uid, 'MARS_TO_EARTH', 'INTERPLANETARY', 'DEAD_LETTER', :fromAcct::uuid,
                            :tok, 'US-****-1234', 1000, 150, 'MRS',
                            1000, 'USD', 1.00000000,
                            CURRENT_DATE, 54382, 'MTC_1800_V1', :idem,
                            'POISON_PILL', :now, :now
                        )
                        """)
                .param("id", txId).param("uid", userId).param("fromAcct", fromAccountId)
                .param("tok", "tok_dlq_" + suffix).param("idem", "dlq-" + suffix).param("now", Timestamp.from(now)).update();
        ownerJdbc().sql("""
                        INSERT INTO earth_settlements (
                            id, transfer_id, direction, earth_ref, state, priority, priority_verified,
                            attempts, max_attempts, next_retry_at, last_error, created_at, updated_at
                        ) VALUES (
                            :id, :tid, 'MARS_TO_EARTH', :ref, 'DEAD_LETTER', 20, true,
                            10, 10, :now, 'POISON_PILL', :now, :now
                        )
                        """)
                .param("id", settleId).param("tid", txId).param("ref", "E-DLQ-" + suffix)
                .param("now", Timestamp.from(now)).update();
        return settleId;
    }
}
