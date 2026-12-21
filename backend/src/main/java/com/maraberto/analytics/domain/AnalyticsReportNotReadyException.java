package com.maraberto.analytics.domain;

/** Relatório ainda não está pronto (ou expirou) para download (HTTP 409/410). */
public class AnalyticsReportNotReadyException extends RuntimeException {

    private final boolean expired;

    public AnalyticsReportNotReadyException(String message, boolean expired) {
        super(message);
        this.expired = expired;
    }

    public boolean expired() {
        return expired;
    }
}
