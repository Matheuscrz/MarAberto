package com.maraberto.analytics.domain;

/**
 * Exceção lançada quando o solicitante excede o limite de taxa ou de relatórios
 * concorrentes na fila de geração de PDFs.
 */
public class AnalyticsReportRateLimitException extends RuntimeException {

    private final long retryAfterSeconds;

    public AnalyticsReportRateLimitException(String message, long retryAfterSeconds) {
        super(message);
        this.retryAfterSeconds = Math.max(1L, retryAfterSeconds);
    }

    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
