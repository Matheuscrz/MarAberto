package com.maraberto.analytics.domain;

/** Relatório não encontrado ou fora do escopo do solicitante (HTTP 404). */
public class AnalyticsReportNotFoundException extends RuntimeException {

    public AnalyticsReportNotFoundException(String message) {
        super(message);
    }
}
