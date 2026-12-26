package com.bankofmars.shared.web;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TraceIdFilterTest {

    private final TraceIdFilter filter = new TraceIdFilter();

    @AfterEach
    void clearMdc() {
        MDC.remove(TraceContext.TRACE_ID_MDC_KEY);
    }

    @Test
    void hasHighestPrecedenceOrder() {
        Order order = TraceIdFilter.class.getAnnotation(Order.class);
        assertThat(order).isNotNull();
        assertThat(order.value()).isEqualTo(Ordered.HIGHEST_PRECEDENCE);
    }

    @Test
    void traceContextFallsBackToUnknownWhenMissingOrBlank() {
        MDC.remove(TraceContext.TRACE_ID_MDC_KEY);
        assertThat(TraceContext.currentTraceId()).isEqualTo("unknown");

        MDC.put(TraceContext.TRACE_ID_MDC_KEY, "   ");
        assertThat(TraceContext.currentTraceId()).isEqualTo("unknown");
    }

    @Test
    void extractsTraceIdFromValidW3cTraceparentAndTakesPrecedence() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(TraceIdFilter.TRACEPARENT_HEADER, "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        request.addHeader(TraceIdFilter.TRACE_ID_HEADER, "fallback-header-id");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> seenInChain = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> seenInChain.set(TraceContext.currentTraceId()));

        assertThat(seenInChain.get()).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
        assertThat(response.getHeader(TraceIdFilter.TRACE_ID_HEADER)).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
        assertThat(MDC.get(TraceContext.TRACE_ID_MDC_KEY)).isNull();
    }

    @Test
    void extractsTraceIdFromFutureVersionTraceparent() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(
                TraceIdFilter.TRACEPARENT_HEADER,
                "01-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa-bbbbbbbbbbbbbbbb-00-future"
        );
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
            assertThat(MDC.get(TraceContext.TRACE_ID_MDC_KEY)).isEqualTo("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        });

        assertThat(response.getHeader(TraceIdFilter.TRACE_ID_HEADER)).isEqualTo("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        assertThat(MDC.get(TraceContext.TRACE_ID_MDC_KEY)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ff-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
            "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01-extra",
            "00-00000000000000000000000000000000-00f067aa0ba902b7-01",
            "00-4bf92f3577b34da6a3ce929d0e0e4736-0000000000000000-01",
            "00-4BF92F3577B34DA6A3CE929D0E0E4736-00f067aa0ba902b7-01",
            "invalid-traceparent"
    })
    void rejectsInvalidTraceparentAndFallsBackToSanitizedXTraceId(String invalidTraceparent)
            throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(TraceIdFilter.TRACEPARENT_HEADER, invalidTraceparent);
        request.addHeader(TraceIdFilter.TRACE_ID_HEADER, "safe_client.id-01");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
            assertThat(TraceContext.currentTraceId()).isEqualTo("safe_client.id-01");
        });

        assertThat(response.getHeader(TraceIdFilter.TRACE_ID_HEADER)).isEqualTo("safe_client.id-01");
        assertThat(MDC.get(TraceContext.TRACE_ID_MDC_KEY)).isNull();
    }

    @Test
    void acceptsTrimmedSafeXTraceId() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(TraceIdFilter.TRACE_ID_HEADER, "  550e8400-e29b-41d4-a716-446655440000  ");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
            assertThat(TraceContext.currentTraceId()).isEqualTo("550e8400-e29b-41d4-a716-446655440000");
        });

        assertThat(response.getHeader(TraceIdFilter.TRACE_ID_HEADER))
                .isEqualTo("550e8400-e29b-41d4-a716-446655440000");
        assertThat(MDC.get(TraceContext.TRACE_ID_MDC_KEY)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "   ",
            "bad\r\nInjected: true",
            "contains space",
            "bad<script>",
            "a/b/c",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
    })
    void rejectsUnsafeXTraceIdAndGeneratesHex32(String unsafeTraceId) throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(TraceIdFilter.TRACE_ID_HEADER, unsafeTraceId);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> seenInChain = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> seenInChain.set(MDC.get(TraceContext.TRACE_ID_MDC_KEY)));

        assertThat(seenInChain.get()).matches("^[0-9a-f]{32}$");
        assertThat(response.getHeader(TraceIdFilter.TRACE_ID_HEADER)).isEqualTo(seenInChain.get());
        assertThat(MDC.get(TraceContext.TRACE_ID_MDC_KEY)).isNull();
    }

    @Test
    void generatesHex32WhenNoHeadersProvided() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> seenInChain = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> seenInChain.set(TraceContext.currentTraceId()));

        assertThat(seenInChain.get()).matches("^[0-9a-f]{32}$");
        assertThat(response.getHeader(TraceIdFilter.TRACE_ID_HEADER)).isEqualTo(seenInChain.get());
        assertThat(MDC.get(TraceContext.TRACE_ID_MDC_KEY)).isNull();
    }

    @Test
    void clearsMdcWhenFilterChainThrows() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(TraceIdFilter.TRACE_ID_HEADER, "req-error-trace");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatThrownBy(() -> filter.doFilter(request, response, (req, res) -> {
            assertThat(MDC.get(TraceContext.TRACE_ID_MDC_KEY)).isEqualTo("req-error-trace");
            throw new IllegalStateException("downstream failure");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(MDC.get(TraceContext.TRACE_ID_MDC_KEY)).isNull();
        assertThat(response.getHeader(TraceIdFilter.TRACE_ID_HEADER)).isEqualTo("req-error-trace");
    }

    @Test
    void restoresPreviousMdcTraceIdWhenPresent() throws ServletException, IOException {
        MDC.put(TraceContext.TRACE_ID_MDC_KEY, "outer-trace");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(TraceIdFilter.TRACE_ID_HEADER, "inner-trace");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
            assertThat(MDC.get(TraceContext.TRACE_ID_MDC_KEY)).isEqualTo("inner-trace");
        });

        assertThat(MDC.get(TraceContext.TRACE_ID_MDC_KEY)).isEqualTo("outer-trace");
    }
}
