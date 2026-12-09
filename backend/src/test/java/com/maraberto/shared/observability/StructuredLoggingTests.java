package com.maraberto.shared.observability;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import net.logstash.logback.encoder.LogstashEncoder;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

class StructuredLoggingTests {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void jsonEncoderIncludesCorrelationFieldsAndRestoresMdcAfterScope() throws Exception {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        LogstashEncoder encoder = new LogstashEncoder();
        encoder.setContext(context);
        encoder.setTimeZone("UTC");
        encoder.setIncludeContext(false);
        encoder.setIncludeMdc(true);
        encoder.setCustomFields("{\"service\":\"maraberto-backend\",\"env\":\"test\",\"category\":\"sos\"}");
        encoder.start();

        Logger logger = context.getLogger("com.maraberto.emergency.TestLogger");
        String json;
        try (CorrelationContext.Scope ignored = CorrelationContext.scope()
                .put(CorrelationContext.TRACE_ID, "trace-12345678")
                .put(CorrelationContext.CORRELATION_ID, "corr-12345678")
                .put(CorrelationContext.CALL_ID, "call-12345678")
                .put(CorrelationContext.STAGE, "create")
                .put(CorrelationContext.CATEGORY, "sos")) {
            LoggingEvent event = new LoggingEvent(
                    Logger.FQCN,
                    logger,
                    Level.INFO,
                    "SOS {} criado",
                    null,
                    new Object[]{"call-12345678"});
            byte[] encoded = encoder.encode(event);
            json = new String(encoded, StandardCharsets.UTF_8);
        } finally {
            encoder.stop();
        }

        JsonNode node = MAPPER.readTree(json);
        assertThat(node.get("@timestamp").asText()).isNotBlank();
        assertThat(node.get("service").asText()).isEqualTo("maraberto-backend");
        assertThat(node.get("level").asText()).isEqualTo("INFO");
        assertThat(node.get("traceId").asText()).isEqualTo("trace-12345678");
        assertThat(node.get("correlationId").asText()).isEqualTo("corr-12345678");
        assertThat(node.get("callId").asText()).isEqualTo("call-12345678");
        assertThat(node.get("stage").asText()).isEqualTo("create");
        assertThat(node.get("category").asText()).isEqualTo("sos");
        assertThat(node.get("message").asText()).isEqualTo("SOS call-12345678 criado");
        assertThat(json).doesNotContain("latitude").doesNotContain("longitude").doesNotContain("cpf");

        assertThat(MDC.get(CorrelationContext.CORRELATION_ID)).isNull();
        assertThat(MDC.get(CorrelationContext.CALL_ID)).isNull();
    }
}
