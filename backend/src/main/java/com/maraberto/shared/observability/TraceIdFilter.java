package com.maraberto.shared.observability;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Identificadores de correlação por requisição.
 *
 * <p>O {@code X-Request-Id} recebido só é aceito quando tem formato seguro;
 * caso contrário, um novo é gerado. O valor vai para o MDC ({@code traceId}),
 * para o cabeçalho da resposta e, quando a requisição produz um ato auditado,
 * para a coluna {@code audit_log.trace_id}.
 *
 * <p>O {@code correlationId} é o identificador durável da operação de negócio.
 * No SOS ele nasce aqui (o {@code traceId} da abertura) e segue para
 * {@code emergency_calls}, outbox, RabbitMQ, STOMP/Push e ACK. Quando o cliente
 * envia {@code X-Correlation-Id}, ele é aceito como fallback — útil para
 * integrar a sonda sintética e clientes que já têm um id de operação.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class TraceIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Request-Id";
    public static final String CORRELATION_HEADER = "X-Correlation-Id";
    public static final String MDC_KEY = CorrelationContext.TRACE_ID;

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String traceId = CorrelationContext.safeOrDefault(request.getHeader(HEADER));
        String correlationId = CorrelationContext.isSafe(request.getHeader(CORRELATION_HEADER))
                ? request.getHeader(CORRELATION_HEADER)
                : traceId;

        MDC.put(MDC_KEY, traceId);
        MDC.put(CorrelationContext.CORRELATION_ID, correlationId);
        response.setHeader(HEADER, traceId);
        response.setHeader(CORRELATION_HEADER, correlationId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
            MDC.remove(CorrelationContext.CORRELATION_ID);
        }
    }
}
