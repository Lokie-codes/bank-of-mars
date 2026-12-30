package com.bankofmars.earth;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class EarthOpenApiConfig {

    @Bean
    public OpenAPI earthCorrespondentOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Bank of Mars — Earth Correspondent API")
                        .version("2.2.0")
                        .description("""
                                Independent Earth correspondent clearing bank simulator communicating with Mars Core
                                over Ed25519-signed canonical WireEnvelope v1 payloads.

                                **Security:** `/internal/wire/receive` verifies Ed25519 signatures and fails closed
                                (`earth.require-known-key=true` by default). Configure `EARTH_TRUSTED_MARS_KEY_ID` and
                                `EARTH_TRUSTED_MARS_PUBLIC_KEY_B64` to register trusted Mars public keys on startup.
                                """));
    }
}
