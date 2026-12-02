package com.maraberto.identity.api;

import java.util.UUID;

/**
 * Payload de e-mail transacional entregue pelo adaptador de transporte
 * (RabbitMQ Stream ou envio direto quando o broker está desligado).
 */
public record EmailDispatchMessage(
        UUID eventId,
        String toEmail,
        String subject,
        String body) {
}
