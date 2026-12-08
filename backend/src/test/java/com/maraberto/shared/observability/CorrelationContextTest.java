package com.maraberto.shared.observability;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class CorrelationContextTest {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void correlationFallsBackToTrace() {
        MDC.put(CorrelationContext.TRACE_ID, "trace-1");
        assertThat(CorrelationContext.correlationIdOrTrace()).isEqualTo("trace-1");

        MDC.put(CorrelationContext.CORRELATION_ID, "correlation-1");
        assertThat(CorrelationContext.correlationIdOrTrace()).isEqualTo("correlation-1");
    }

    @Test
    void rejectsUnsafeValuesAndGeneratesIds() {
        assertThat(CorrelationContext.isSafe("sos:op-1")).isTrue();
        assertThat(CorrelationContext.isSafe("bad value")).isFalse();
        assertThat(CorrelationContext.isSafe(null)).isFalse();
        assertThat(CorrelationContext.safeOrDefault("bad value")).isNotBlank();
        assertThat(CorrelationContext.safeOrDefault("sos:op-1")).isEqualTo("sos:op-1");
    }

    @Test
    void scopeRestoresPreviousMdcValues() {
        MDC.put(CorrelationContext.TRACE_ID, "outer-trace");
        MDC.put(CorrelationContext.CORRELATION_ID, "outer-correlation");

        String runId;
        try (CorrelationContext.Scope scope = CorrelationContext.jobScope("sos-escalation")) {
            runId = scope.runId();
            assertThat(runId).isNotBlank();
            assertThat(CorrelationContext.traceId()).isEqualTo(runId);
            assertThat(MDC.get(CorrelationContext.JOB)).isEqualTo("sos-escalation");

            scope.put(CorrelationContext.CALL_ID, "call-1");
            assertThat(MDC.get(CorrelationContext.CALL_ID)).isEqualTo("call-1");
        }

        assertThat(MDC.get(CorrelationContext.TRACE_ID)).isEqualTo("outer-trace");
        assertThat(MDC.get(CorrelationContext.CORRELATION_ID)).isEqualTo("outer-correlation");
        assertThat(MDC.get(CorrelationContext.JOB)).isNull();
        assertThat(MDC.get(CorrelationContext.RUN_ID)).isNull();
        assertThat(MDC.get(CorrelationContext.CALL_ID)).isNull();
    }
}
