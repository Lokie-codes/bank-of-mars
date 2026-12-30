package com.bankofmars.observability;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.AppenderBase;
import java.time.Instant;
import java.util.Map;

/**
 * Logback appender feeding {@link LogRingBuffer#getInstance()} for live in-app log inspection.
 */
public class RingBufferLogAppender extends AppenderBase<ILoggingEvent> {

    private String service = "bank-of-mars-core";

    public void setService(String service) {
        if (service != null && !service.isBlank()) {
            this.service = service;
        }
    }

    @Override
    protected void append(ILoggingEvent event) {
        if (event == null) {
            return;
        }
        Map<String, String> mdc = event.getMDCPropertyMap();
        IThrowableProxy tp = event.getThrowableProxy();
        String exception = tp == null ? null : ThrowableProxyUtil.asString(tp);
        LogRingBuffer ring = LogRingBuffer.getInstance();
        ring.append(new StructuredLogEntry(
                ring.nextId(),
                Instant.ofEpochMilli(event.getTimeStamp()),
                event.getLevel().toString(),
                event.getLoggerName(),
                service,
                event.getThreadName(),
                event.getFormattedMessage(),
                emptyToNull(mdc.get("traceId")),
                emptyToNull(mdc.get("spanId")),
                emptyToNull(mdc.get("transferId")),
                emptyToNull(mdc.get("userId")),
                emptyToNull(mdc.get("colonyCode")),
                exception));
    }

    private static String emptyToNull(String value) {
        return (value == null || value.isBlank()) ? null : value;
    }
}
