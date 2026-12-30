package com.bankofmars.observability;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.LayoutBase;
import java.time.Instant;
import java.util.Map;

/**
 * Zero-dependency single-line JSON Logback layout emitting Bank of Mars structured fields
 * ({@code timestamp, level, logger, service, thread, message, traceId, spanId, transferId,
 * userId, colonyCode, exception}) for Grafana Loki / Promtail ingestion.
 */
public class StructuredJsonLogLayout extends LayoutBase<ILoggingEvent> {

    private String service = "bank-of-mars-core";

    public void setService(String service) {
        if (service != null && !service.isBlank()) {
            this.service = service;
        }
    }

    @Override
    public String doLayout(ILoggingEvent event) {
        Map<String, String> mdc = event.getMDCPropertyMap();
        StringBuilder sb = new StringBuilder(256);
        sb.append('{');
        appendField(sb, "timestamp", Instant.ofEpochMilli(event.getTimeStamp()).toString(), true);
        appendField(sb, "level", event.getLevel().toString(), false);
        appendField(sb, "logger", event.getLoggerName(), false);
        appendField(sb, "service", service, false);
        appendField(sb, "thread", event.getThreadName(), false);
        appendField(sb, "message", event.getFormattedMessage(), false);
        appendOptional(sb, "traceId", mdc.get("traceId"));
        appendOptional(sb, "spanId", mdc.get("spanId"));
        appendOptional(sb, "transferId", mdc.get("transferId"));
        appendOptional(sb, "userId", mdc.get("userId"));
        appendOptional(sb, "colonyCode", mdc.get("colonyCode"));
        IThrowableProxy tp = event.getThrowableProxy();
        if (tp != null) {
            appendField(sb, "exception", ThrowableProxyUtil.asString(tp), false);
        }
        sb.append("}\n");
        return sb.toString();
    }

    private static void appendOptional(StringBuilder sb, String key, String value) {
        if (value != null && !value.isBlank()) {
            appendField(sb, key, value, false);
        }
    }

    private static void appendField(StringBuilder sb, String key, String value, boolean first) {
        if (!first) {
            sb.append(',');
        }
        sb.append('"').append(key).append("\":\"");
        escapeJson(sb, value == null ? "" : value);
        sb.append('"');
    }

    private static void escapeJson(StringBuilder sb, String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
    }
}
