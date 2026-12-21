package com.maraberto.analytics.domain;

/** Ciclo de vida de um relatório PDF assíncrono. */
public enum ReportStatus {
    PENDING,
    PROCESSING,
    READY,
    FAILED,
    EXPIRED
}
