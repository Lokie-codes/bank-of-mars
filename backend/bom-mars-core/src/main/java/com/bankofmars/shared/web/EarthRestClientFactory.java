package com.bankofmars.shared.web;

import java.time.Duration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Factory for outbound HTTP clients targeting the companion Earth correspondent service
 * with explicit connect/read timeouts so slow or blacked-out links never pin virtual threads indefinitely.
 */
public final class EarthRestClientFactory {

    private EarthRestClientFactory() {
    }

    public static RestClient create(String baseUrl, Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
    }
}
