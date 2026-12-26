package com.bankofmars.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.GenericContainer;

public final class RedisTestContainer {

    private static final int REDIS_PORT = 6379;
    private static final GenericContainer<?> CONTAINER;

    static {
        CONTAINER = new GenericContainer<>("redis:7-alpine").withExposedPorts(REDIS_PORT);
        CONTAINER.start();
    }

    private RedisTestContainer() {}

    public static String host() {
        return CONTAINER.getHost();
    }

    public static int port() {
        return CONTAINER.getMappedPort(REDIS_PORT);
    }

    public static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", CONTAINER::getHost);
        registry.add("spring.data.redis.port", () -> CONTAINER.getMappedPort(REDIS_PORT));
    }
}
