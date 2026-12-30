package com.bankofmars.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Interactive OpenAPI 3 / Swagger UI configuration for Bank of Mars Core API.
 * Adds a global Bearer JWT security scheme and logical {@link GroupedOpenApi} tabs so callers
 * can browse Public, Customer Banking, Ops & Admin, Analytics & Observability, or Internal Wire APIs.
 */
@Configuration
public class OpenApiConfig {

    private static final String BEARER_SCHEME = "bearerAuth";

    @Bean
    public OpenAPI bankOfMarsOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Bank of Mars — Core Banking API")
                        .version("2.2.0")
                        .description("""
                                Dual-planet core banking modular monolith (Mars Core).

                                **Key API Guarantees:**
                                - **Money:** flat integer minor units (`UNI` non-ISO 4217 ticker; 1 UNI = 100 cents), 8dp FX strings.
                                - **Idempotency:** user-scoped `Idempotency-Key` (30-day TTL) enforced on transfer, cancel, reverse, and DLQ replay POSTs.
                                - **Pagination:** opaque Base64URL keyset cursors (with truncated SHA-256 integrity tag) on accounts, ledgers, transfers, queues, and audit trails.
                                - **Caching:** weak `ETag` + `If-None-Match` (`304 Not Modified`) on `/api/v1/status` and `/api/v1/earth-link/conjunction`.
                                - **Wire Security:** Ed25519 signature verification failing closed by default on both Earth `/internal/wire/receive` and Mars `/internal/wire/ack`.

                                **Quick Start (demo profile):**
                                1. Call `POST /api/v1/auth/login` with a seeded account:
                                   - **Admin:** `admin@bankofmars.local` / `MarsAdminPass!2026`
                                   - **Ops:** `ops@bankofmars.local` / `MarsOpsPass!2026`
                                   - **Customer:** `aria.vance@gale.mars` / `MarsDemoPass!2026`
                                2. Copy the returned `accessToken` and click **Authorize** above (paste token only — Swagger prepends `Bearer`).
                                """)
                        .contact(new Contact().name("Bank of Mars Engineering")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_SCHEME))
                .components(new Components()
                        .addSecuritySchemes(BEARER_SCHEME, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("Paste the RS256 accessToken returned by POST /api/v1/auth/login")));
    }

    @Bean
    public GroupedOpenApi allApisGroup() {
        return GroupedOpenApi.builder()
                .group("all")
                .displayName("All APIs")
                .pathsToMatch("/api/v1/**", "/internal/wire/**")
                .build();
    }

    @Bean
    public GroupedOpenApi publicGroup() {
        return GroupedOpenApi.builder()
                .group("public")
                .displayName("Public & Mars24")
                .pathsToMatch("/api/v1/status", "/api/v1/time/**", "/api/v1/earth-link/**", "/api/v1/track/**")
                .build();
    }

    @Bean
    public GroupedOpenApi bankingGroup() {
        return GroupedOpenApi.builder()
                .group("banking")
                .displayName("Auth, Accounts & Transfers")
                .pathsToMatch(
                        "/api/v1/auth/**",
                        "/api/v1/accounts/**",
                        "/api/v1/funding-instruments/**",
                        "/api/v1/transfers/**",
                        "/api/v1/notifications/**")
                .build();
    }

    @Bean
    public GroupedOpenApi adminGroup() {
        return GroupedOpenApi.builder()
                .group("admin")
                .displayName("Ops & Admin")
                .pathsToMatch("/api/v1/admin/**")
                .build();
    }

    @Bean
    public GroupedOpenApi observabilityGroup() {
        return GroupedOpenApi.builder()
                .group("observability")
                .displayName("Analytics, Logs & Audit")
                .pathsToMatch("/api/v1/analytics/**", "/api/v1/logs", "/api/v1/audit")
                .build();
    }

    @Bean
    public GroupedOpenApi internalWireGroup() {
        return GroupedOpenApi.builder()
                .group("internal-wire")
                .displayName("Internal Wire (Ed25519)")
                .pathsToMatch("/internal/wire/**")
                .build();
    }
}
