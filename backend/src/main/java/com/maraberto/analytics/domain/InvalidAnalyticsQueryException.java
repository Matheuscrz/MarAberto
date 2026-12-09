package com.maraberto.analytics.domain;

/** Erro de validação de parâmetros analíticos (devolvido como 400 RFC 9457). */
public class InvalidAnalyticsQueryException extends RuntimeException {

    public InvalidAnalyticsQueryException(String message) {
        super(message);
    }
}
