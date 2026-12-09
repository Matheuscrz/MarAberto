package com.maraberto.shared.observability;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class TraceIdFilterTest {

    private final TraceIdFilter filter = new TraceIdFilter();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void generatesTraceAndUsesItAsCorrelation() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> trace = new AtomicReference<>();
        AtomicReference<String> correlation = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> {
            trace.set(MDC.get(CorrelationContext.TRACE_ID));
            correlation.set(MDC.get(CorrelationContext.CORRELATION_ID));
        });

        assertThat(trace.get()).isNotBlank();
        assertThat(correlation.get()).isEqualTo(trace.get());
        assertThat(response.getHeader(TraceIdFilter.HEADER)).isEqualTo(trace.get());
        assertThat(response.getHeader(TraceIdFilter.CORRELATION_HEADER)).isEqualTo(correlation.get());
        assertThat(MDC.get(CorrelationContext.TRACE_ID)).isNull();
        assertThat(MDC.get(CorrelationContext.CORRELATION_ID)).isNull();
    }

    @Test
    void acceptsSafeRequestAndCorrelationHeaders() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/");
        request.addHeader(TraceIdFilter.HEADER, "trace-abc-123");
        request.addHeader(TraceIdFilter.CORRELATION_HEADER, "sos-operation-1");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> trace = new AtomicReference<>();
        AtomicReference<String> correlation = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> {
            trace.set(MDC.get(CorrelationContext.TRACE_ID));
            correlation.set(MDC.get(CorrelationContext.CORRELATION_ID));
        });

        assertThat(trace.get()).isEqualTo("trace-abc-123");
        assertThat(correlation.get()).isEqualTo("sos-operation-1");
        assertThat(response.getHeader(TraceIdFilter.HEADER)).isEqualTo("trace-abc-123");
        assertThat(response.getHeader(TraceIdFilter.CORRELATION_HEADER)).isEqualTo("sos-operation-1");
    }

    @Test
    void rejectsUnsafeHeaders() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/");
        request.addHeader(TraceIdFilter.HEADER, "bad value\ninjected");
        request.addHeader(TraceIdFilter.CORRELATION_HEADER, "x".repeat(200));
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> trace = new AtomicReference<>();
        AtomicReference<String> correlation = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> {
            trace.set(MDC.get(CorrelationContext.TRACE_ID));
            correlation.set(MDC.get(CorrelationContext.CORRELATION_ID));
        });

        assertThat(trace.get()).isNotBlank();
        assertThat(trace.get()).doesNotContain("injected");
        assertThat(correlation.get()).isEqualTo(trace.get());
    }
}
